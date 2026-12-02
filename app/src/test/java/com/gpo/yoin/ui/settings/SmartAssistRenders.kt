package com.gpo.yoin.ui.settings

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.res.stringResource
import com.gpo.yoin.R
import com.gpo.yoin.data.highlight.NanoStatus
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiTier
import com.gpo.yoin.player.sing.SingModelDownloadStatus
import com.gpo.yoin.player.sing.SingModelOverview
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.settings.ai.AiSettingsPageBody
import com.gpo.yoin.ui.settings.ai.AiSettingsState
import com.gpo.yoin.ui.settings.ai.AiSettingsStateActions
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
 * Review renders of Settings › Smart assist (prototype 2026-12-02; not a check: skipped unless YOIN_RENDER_OUT
 * names a folder): the Settings root with the renamed row, the Smart assist page with header A (doodle) and
 * B (looping scenes), and its Online AI, Lyrics, Home and Music links sub-pages, at phone (412dp) and tablet portrait
 * (800dp) widths, light and dark, English and Chinese. `scenesLoop*` writes header B as a 30 fps frame
 * sequence (`<out>/loop-<locale>-<theme>/NNNN.png`) for ffmpeg and key frames.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*SmartAssistRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SmartAssistRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "en-w412dp-h1200dp-notnight-xhdpi")
    @Test fun phoneEnLight() = pages("phone", 412, 1200, "en", "light")

    @Config(qualifiers = "en-w412dp-h1200dp-night-xhdpi")
    @Test fun phoneEnDark() = pages("phone", 412, 1200, "en", "dark")

    @Config(qualifiers = "zh-rCN-w412dp-h1200dp-notnight-xhdpi")
    @Test fun phoneZhLight() = pages("phone", 412, 1200, "zh", "light")

    @Config(qualifiers = "zh-rCN-w412dp-h1200dp-night-xhdpi")
    @Test fun phoneZhDark() = pages("phone", 412, 1200, "zh", "dark")

    @Config(qualifiers = "en-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletEnLight() = pages("tablet", 800, 1280, "en", "light")

    @Config(qualifiers = "en-w800dp-h1280dp-night-xhdpi")
    @Test fun tabletEnDark() = pages("tablet", 800, 1280, "en", "dark")

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletZhLight() = pages("tablet", 800, 1280, "zh", "light")

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night-xhdpi")
    @Test fun tabletZhDark() = pages("tablet", 800, 1280, "zh", "dark")

    @Config(qualifiers = "zh-rCN-w412dp-h1200dp-notnight-xhdpi")
    @Test fun scenesLoopZhLight() = loop("zh", "light")

    @Config(qualifiers = "en-w412dp-h1200dp-notnight-xhdpi")
    @Test fun scenesLoopEnLight() = loop("en", "light")

    @Config(qualifiers = "zh-rCN-w412dp-h1200dp-night-xhdpi")
    @Test fun scenesLoopZhDark() = loop("zh", "dark")

    private enum class Page(val file: String) {
        Root("1-settings-root"),
        AssistA("2-assist-A-doodle"),
        AssistB("3-assist-B-scenes"),
        OnlineAi("4-sub-online-ai"),
        Lyrics("5-sub-lyrics"),
        Home("6-sub-home"),
        MusicLinks("7-sub-music-links"),
    }

    private fun pages(device: String, widthDp: Int, heightDp: Int, locale: String, theme: String) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set", root != null)
        root!!.mkdirs()
        rule.mainClock.autoAdvance = false
        var page by mutableStateOf(Page.Root)
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                    PageUnderTest(page)
                }
            }
        }
        Page.entries.forEach { p ->
            rule.runOnIdle { page = p }
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            // Long enough for the doodle to finish drawing; header B stays on its first scene, settled.
            rule.mainClock.advanceTimeBy(if (p == Page.AssistB) 2_400L else 4_600L)
            save(rule.onRoot().captureToImage().asAndroidBitmap(), File(root, "${p.file}-$device-$locale-$theme.png"))
        }
    }

    /** Header B from its first frame over a little more than one loop, at exactly 30 fps. */
    private fun loop(locale: String, theme: String) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set", root != null)
        val dir = File(root, "loop-$locale-$theme").apply { mkdirs() }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 1200) {
                    PageUnderTest(Page.AssistB)
                }
            }
        }
        var t = 0L
        var frame = 0
        while (frame * 1000L / 30L < LoopCaptureMs) {
            val target = frame * 1000L / 30L
            // Exactly to the frame's time (not rounded up to the next 16 ms vsync).
            rule.mainClock.advanceTimeBy(target - t, ignoreFrameDuration = true)
            t = target
            val band = rule.onNodeWithTag(AssistHeaderTag).captureToImage().asAndroidBitmap()
            save(band, File(dir, "%04d.png".format(frame)))
            frame++
        }
    }

    @Composable
    private fun PageUnderTest(page: Page) {
        val state = remember { sampleState() }
        val actions = remember { object : SmartAssistActions {} }
        when (page) {
            Page.Root -> SettingsContent(
                uiState = SettingsUiState.Content(
                    profileCards = SampleCards,
                    activeProfileId = SampleCards.first().id,
                    canAddProfile = true,
                    cacheSizeBytes = 10_700_000L,
                    geminiApiKey = "AIza-sample",
                    aiPrefs = state.aiPrefs,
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
            )
            Page.AssistA, Page.AssistB -> CompositionLocalProvider(
                LocalAssistHeader provides if (page == Page.AssistA) AssistHeader.Doodle else AssistHeader.Scenes,
            ) {
                SettingsFeaturePageFrame(title = stringResource(R.string.settings_assist_title), onBackClick = {}) {
                    SmartAssistPageBody(state = state, actions = actions)
                }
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
                )
            }
            Page.Lyrics -> SettingsFeaturePageFrame(
                title = stringResource(R.string.assist_lyrics_title),
                onBackClick = {},
            ) { AssistLyricsPageBody(state = state, actions = actions) }
            Page.Home -> SettingsFeaturePageFrame(
                title = stringResource(R.string.assist_home_title),
                onBackClick = {},
            ) { AssistHomePageBody(state = state, actions = actions) }
            Page.MusicLinks -> SettingsFeaturePageFrame(
                title = stringResource(R.string.settings_music_links_title),
                onBackClick = {},
            ) {
                var off by remember { mutableStateOf(emptySet<String>()) }
                MusicLinksPageBody(
                    enabled = true,
                    onEnabledChange = {},
                    disabledServices = off,
                    onServiceChange = { name, on -> off = if (on) off - name else off + name },
                )
            }
        }
    }

    private fun sampleState() = SmartAssistState(
        aiPrefs = AiProviderPrefs(provider = AiProvider.Gemini, tier = AiTier.Good),
        geminiKey = "AIza-sample",
        targetLanguage = "Simplified Chinese",
        clipboardOn = true,
        nano = NanoStatus.AVAILABLE,
        lyricCardsOn = true,
        greetingsOn = true,
        followUpsOn = false,
        singModel = SingModelOverview(status = SingModelDownloadStatus.NotDownloaded, expectedDownloadBytes = 4_300_000L),
    )

    private fun save(bitmap: Bitmap, file: File) {
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        /** Five scenes and a little: a whole loop that starts on a change (the first scene has no entrance). */
        const val LoopCaptureMs = SceneDwellMs * 5 + 1_600L

        val SampleCards = listOf(
            ProfileCard(id = "am", displayName = "Apple Music", subtitle = null, provider = ProviderKind.APPLE_MUSIC, isActive = true),
            ProfileCard(id = "sp", displayName = "51", subtitle = null, provider = ProviderKind.SPOTIFY, isActive = false, avatarShape = 1),
            ProfileCard(
                id = "nav",
                displayName = "p2o51",
                subtitle = "navidrome.example.com",
                provider = ProviderKind.SUBSONIC,
                isActive = false,
                avatarShape = 2,
            ),
        )
    }
}
