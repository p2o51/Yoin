package com.gpo.yoin.motionbook

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import com.gpo.yoin.shared.share.ShareLayout
import com.gpo.yoin.shared.share.ShareSong
import com.gpo.yoin.shared.share.ShareTab
import com.gpo.yoin.shared.share.ShareTone
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.LocalShareLayoutStore
import com.gpo.yoin.ui.nowplaying.LyricsShareFormat
import com.gpo.yoin.ui.nowplaying.LyricsSharePick
import com.gpo.yoin.ui.nowplaying.SaveStatus
import com.gpo.yoin.ui.nowplaying.ShareContent
import com.gpo.yoin.ui.nowplaying.ShareLayoutStore
import com.gpo.yoin.ui.nowplaying.ShareSheetBody
import com.gpo.yoin.ui.nowplaying.ShareThumbTagPrefix
import com.gpo.yoin.shared.share.YoinShareCards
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
 * Motion book: the share sheet switching card layout, then colour. The sheet's real body —
 * [ShareSheetBody], on the Lyrics tab with two lines picked — in the sheet's frame (M3's rounded top,
 * drag handle and container colour over a 32 % scrim, as ShareRenderTest frames it: the real
 * ModalBottomSheet is a dialog window of its own, which a capture here misses). Layout and tone are the
 * sheet's own state hoisted (ShareSheet keeps them the same way). A scripted finger taps the Poster
 * thumbnail (the preview's AnimatedContent cross-fades and resizes on the Expressive spatial spring),
 * then the Deep swatch (the image cross-fades its colours, the swatch squares off). On nothing apart
 * from the scrim. Not a check: skipped unless YOIN_MOTION_OUT is set.
 *
 * `YOIN_MOTION_OUT=/path/motion-book ./gradlew :app:testDebugUnitTest --tests '*ShareSheetSwitchMotion'`
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShareSheetSwitchMotion {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun shareLight() = record("share/share_frames")

    @Config(qualifiers = "en-w412dp-h915dp-night-xxxhdpi")
    @Test fun shareDark() = record("share/share_dark_frames")

    private fun record(name: String) {
        val root = MotionStage.outRoot
        assumeTrue("YOIN_MOTION_OUT not set", root != null)
        val (original, loader) = MotionStage.serveCover(MotionSong.CoverResource)
        try {
            stage(File(root!!, name))
        } finally {
            SingletonImageLoader.setUnsafe(original)
            loader.shutdown()
        }
    }

    private fun stage(dir: File) {
        val scheme = MotionStage.coverScheme(MotionStage.loadBitmap(MotionSong.CoverResource))
        val lines = MotionSong.lyrics(withTranslation = false)
        val content = ShareContent(
            song = ShareSong(
                songId = "motion-1",
                title = MotionSong.Title,
                artist = MotionSong.Artist,
                coverArtUrl = MotionSong.CoverUrl,
                albumName = MotionSong.Album,
                durationMs = MotionSong.DurationMs,
            ),
            lyrics = LyricsSharePick(lines = listOf(lines[4], lines[5])),
        )
        var layout by mutableStateOf(ShareLayout.LyricsClassic)
        var tone by mutableStateOf(YoinShareCards.defaultTone(ShareTab.Lyrics))
        MotionStage.useMillisecondFrames(rule)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MotionStage.TransparentWindow()
            YoinTheme(colorSchemeOverride = scheme) {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    CompositionLocalProvider(LocalShareLayoutStore provides ShareLayoutStore.InMemory()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .testTag(MotionStage.StageTag)
                                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                                .padding(top = 32.dp + 24.dp),
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(BottomSheetDefaults.ExpandedShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainer),
                            ) {
                                BottomSheetDefaults.DragHandle()
                                ShareSheetBody(
                                    content = content,
                                    tabs = content.tabs,
                                    tab = ShareTab.Lyrics,
                                    layout = layout,
                                    format = LyricsShareFormat.Card,
                                    tone = tone,
                                    layers = remember { mutableMapOf() },
                                    wide = false,
                                    windowHeight = 915.dp,
                                    navBottom = 24.dp,
                                    title = "Share",
                                    canSave = true,
                                    saveStatus = SaveStatus.Idle,
                                    sharing = false,
                                    onTab = {},
                                    onLayout = { layout = it },
                                    onFormat = {},
                                    onTone = { tone = it },
                                    onSave = {},
                                    onShare = {},
                                )
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000L, ignoreFrameDuration = true)

        val stage = MotionStage(rule, dir)
        fun tap(node: SemanticsNodeInteraction) {
            stage.frame { node.performTouchInput { down(center) } }
            stage.frames(4)
            stage.frame { node.performTouchInput { up() } }
        }
        stage.frames(HoldFrames)
        tap(rule.onNodeWithTag("$ShareThumbTagPrefix${ShareLayout.LyricsPoster.name}"))
        stage.frames(BetweenFrames)
        tap(rule.onNodeWithContentDescription("Deep colours", useUnmergedTree = true))
        stage.frames(AfterFrames)
        println("motion-book ${dir.name}: ${stage.frames} frames @60fps = ${"%.3f".format(stage.frames / 60.0)} s; $layout $tone")
    }

    private companion object {
        const val HoldFrames = 30
        const val BetweenFrames = 72
        const val AfterFrames = 66
    }
}
