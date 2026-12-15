package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.player.PlayMode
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
 * Review renders for the Ask card's @ button (YOI-94; not a check: skipped unless YOIN_RENDER_OUT names a
 * folder): Now Playing › About with the Ask card open — before (a song with neither lyrics nor notes, the
 * card as it always was), then with the @ button, its menu open, and lyrics and notes attached.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*AskAttachRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AskAttachRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "w412dp-h915dp-notnight")
    @Test fun phoneEn() = render(Frame.Phone, zh = false)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight")
    @Test fun phoneZh() = render(Frame.Phone, zh = true)

    @Config(qualifiers = "w800dp-h1280dp-notnight")
    @Test fun tabletEn() = render(Frame.Tablet, zh = false)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight")
    @Test fun tabletZh() = render(Frame.Tablet, zh = true)

    private enum class Frame(
        val id: String,
        val width: Int,
        val height: Int,
        val presentation: NowPlayingPresentation,
    ) {
        Phone("phone-412x915", 412, 915, NowPlayingPresentation.Phone),
        Tablet("tablet-800x1280", 800, 1280, NowPlayingPresentation.Enlarged),
    }

    private enum class Step(val id: String) {
        Before("0-before"),
        Closed("1-closed"),
        Menu("2-menu-open"),
        Chips("3-two-chips"),
    }

    private fun render(frame: Frame, zh: Boolean) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        show(frame, zh, bare = true)
        rule.mainClock.advanceTimeBy(2_000L)
        save(dir, "${frame.id}-${if (zh) "zh" else "en"}-${Step.Before.id}")
    }

    // Robolectric sets content once per test: the before shot is its own pass, then the @ flow on one
    // composition.
    @Config(qualifiers = "w412dp-h915dp-notnight")
    @Test fun phoneEnFlow() = flow(Frame.Phone, zh = false)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight")
    @Test fun phoneZhFlow() = flow(Frame.Phone, zh = true)

    @Config(qualifiers = "w800dp-h1280dp-notnight")
    @Test fun tabletEnFlow() = flow(Frame.Tablet, zh = false)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight")
    @Test fun tabletZhFlow() = flow(Frame.Tablet, zh = true)

    private fun flow(frame: Frame, zh: Boolean) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val lang = if (zh) "zh" else "en"
        show(frame, zh, bare = false)
        rule.mainClock.advanceTimeBy(2_000L)
        save(dir, "${frame.id}-$lang-${Step.Closed.id}")

        rule.onAllNodesWithTag(AskAttachButtonTag, useUnmergedTree = true).onFirst().performClick()
        rule.mainClock.advanceTimeBy(1_000L)
        save(dir, "${frame.id}-$lang-${Step.Menu.id}")

        rule.onAllNodesWithTag(askAttachOptionTag(AskAttachment.Lyrics), useUnmergedTree = true).onFirst()
            .performClick()
        rule.mainClock.advanceTimeBy(1_000L)
        rule.onAllNodesWithTag(AskAttachButtonTag, useUnmergedTree = true).onFirst().performClick()
        rule.mainClock.advanceTimeBy(1_000L)
        rule.onAllNodesWithTag(askAttachOptionTag(AskAttachment.Notes), useUnmergedTree = true).onFirst()
            .performClick()
        rule.mainClock.advanceTimeBy(1_000L)
        save(dir, "${frame.id}-$lang-${Step.Chips.id}")
    }

    private fun show(frame: Frame, zh: Boolean, bare: Boolean) {
        val enlarged = frame.presentation == NowPlayingPresentation.Enlarged
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = frame.width, heightDp = frame.height) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(top = if (frame == Frame.Phone) 32.dp else 24.dp, bottom = 24.dp),
                    ) {
                        NowPlayingScreen(
                            uiState = playing(zh, withLyrics = !bare),
                            positionMs = { 50_000L },
                            bufferedMs = { 90_000L },
                            hasAudioSpectrum = false,
                            onTogglePlayPause = {},
                            onSkipNext = {},
                            onSkipPrevious = {},
                            onSeek = {},
                            onRatingChange = {},
                            onToggleFavorite = {},
                            onAddCurrentToPlaylist = {},
                            onSkipToQueueItem = {},
                            aboutUiState = AboutUiState.Ready(about(zh)),
                            askState = AskBarState.Focused,
                            stageMode = NowPlayingStageMode.Expanded,
                            detailPage = NowPlayingDetailPage.About,
                            presentation = frame.presentation,
                            enlarged = if (enlarged) nowPlayingEnlargedSpec(frame.width.dp) else null,
                            notesState = if (bare) emptyList() else notes(zh),
                        )
                    }
                }
            }
        }
    }

    /** The screen and any popup over it (the @ menu is a window of its own), as one picture. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun save(dir: File, name: String) {
        rule.waitForIdle()
        captureScreenRoboImage(
            File(dir, "$name.png").path,
            RoborazziOptions(taskType = RoborazziTaskType.Record),
        )
    }

    private fun playing(zh: Boolean, withLyrics: Boolean) = NowPlayingUiState.Playing(
        songTitle = if (zh) "东京晚安" else "Goodnight, Tokyo",
        artist = if (zh) "子午线" else "The Meridians",
        albumName = if (zh) "玻璃果园" else "Glass Orchard",
        coverArtUrl = null,
        isPlaying = true,
        durationMs = 240_000L,
        songId = "subsonic:2",
        rating = 8.4f,
        isStarred = true,
        lyrics = if (withLyrics) {
            listOf(
                LyricLine(startMs = 30_000L, text = if (zh) "抓住午后最后一点光" else "Hold on to the afterglow"),
                LyricLine(startMs = 48_000L, text = if (zh) "纸灯笼，带我回家" else "Paper lanterns, carry me home"),
                LyricLine(
                    startMs = 66_000L,
                    text = if (zh) "我把傍晚折进纸灯笼" else "I folded the evening into paper lanterns",
                ),
            )
        } else {
            emptyList()
        },
        showLyricsTranslation = false,
        lyricsActionInFlight = null,
        lyricsLoading = false,
        queue = listOf(QueueItem("2", "Goodnight, Tokyo", "The Meridians", null)),
        currentQueueIndex = 0,
        playMode = PlayMode.RepeatAll,
        albumId = "a2",
        artistId = "ar2",
        activityContext = ActivityContext.None,
        serviceFeatures = ServiceFeatureCatalog.subsonic,
    )

    private fun notes(zh: Boolean) = listOf(
        SongNote(
            id = "n1",
            trackId = "2",
            content = if (zh) "副歌那句一出来就想起那年冬天" else "The chorus always takes me back to that winter",
            createdAt = 1L,
            updatedAt = 1L,
            title = "Goodnight, Tokyo",
            artist = "The Meridians",
            positionMs = 48_000L,
        ),
    )

    private fun about(zh: Boolean): List<SongAboutEntry> = listOf(
        SongAboutEntry.CANON_CREATION_TIME to (if (zh) "2019 年" else "2019"),
        SongAboutEntry.CANON_LYRICIST to (if (zh) "子午线" else "The Meridians"),
        SongAboutEntry.CANON_REVIEW to (
            if (zh) {
                "一首关于离开的歌：合成器铺底，鼓点克制，副歌里的纸灯笼把告别写得很轻。"
            } else {
                "A song about leaving: a synth bed, restrained drums, and a chorus where paper lanterns " +
                    "make the goodbye feel light."
            }
            ),
    ).mapIndexed { index, (key, answer) ->
        SongAboutEntry(
            titleKey = "goodnight tokyo",
            artistKey = "the meridians",
            albumKey = "glass orchard",
            titleDisplay = "Goodnight, Tokyo",
            artistDisplay = "The Meridians",
            albumDisplay = "Glass Orchard",
            kind = SongAboutEntry.KIND_CANONICAL,
            entryKey = key,
            promptText = null,
            titleText = null,
            answerText = answer,
            createdAt = index.toLong(),
            updatedAt = index.toLong(),
        )
    }
}
