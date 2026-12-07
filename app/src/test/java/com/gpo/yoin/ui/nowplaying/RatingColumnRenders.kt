package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.golden.GoldenTest
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.player.sing.SingMode
import com.gpo.yoin.player.sing.VocalLevel
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the rating column (not a check: skipped unless YOIN_RENDER_OUT names a folder):
 * the rating bar and the Sing vocal bar that takes its place, at rest, on a phone (393×852), a phone
 * on its side (915×412, the dense two columns) and a tablet (800×1280). One shot per test (the harness
 * keeps a frame across shots), and the clear: the bar held, the heart turned into the clear button, the
 * finger over it and the empty bar after. `<YOIN_RENDER_OUT>/column-<scene>-<theme>-<lang>-<shot>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*RatingColumnRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RatingColumnRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("RatingColumn")

    @Category(GoldenTest::class)
    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun phoneRestLight() = render(Scene.Phone, "light", sing = false)

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun phoneSingLight() = render(Scene.Phone, "light", sing = true)

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night")
    @Test fun phoneRestDark() = render(Scene.Phone, "dark", sing = false)

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night")
    @Test fun phoneSingDark() = render(Scene.Phone, "dark", sing = true)

    @Config(qualifiers = "zh-rCN-w915dp-h412dp-land-notnight")
    @Test fun landRestLight() = render(Scene.Land, "light", sing = false)

    @Config(qualifiers = "zh-rCN-w915dp-h412dp-land-notnight")
    @Test fun landSingLight() = render(Scene.Land, "light", sing = true)

    @Config(qualifiers = "zh-rCN-w915dp-h412dp-land-night")
    @Test fun landRestDark() = render(Scene.Land, "dark", sing = false)

    @Category(GoldenTest::class)
    @Config(qualifiers = "zh-rCN-w915dp-h412dp-land-night")
    @Test fun landSingDark() = render(Scene.Land, "dark", sing = true)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight")
    @Test fun tabletRestLight() = render(Scene.Tablet, "light", sing = false)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight")
    @Test fun tabletSingLight() = render(Scene.Tablet, "light", sing = true)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night")
    @Test fun tabletRestDark() = render(Scene.Tablet, "dark", sing = false)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night")
    @Test fun tabletSingDark() = render(Scene.Tablet, "dark", sing = true)

    // The clear (owner 2026-11-28): rest, the bar held (heart → clear button, mid-morph and settled), the
    // finger over the button, and the empty bar after the drop. `column-<scene>-<theme>-zh-clear-<n>-<state>.png`.

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun phoneClearLight() = renderClear(Scene.Phone, "light")

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night")
    @Test fun phoneClearDark() = renderClear(Scene.Phone, "dark")

    @Config(qualifiers = "zh-rCN-w915dp-h412dp-land-notnight")
    @Test fun landClearLight() = renderClear(Scene.Land, "light")

    @Config(qualifiers = "zh-rCN-w915dp-h412dp-land-night")
    @Test fun landClearDark() = renderClear(Scene.Land, "dark")

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight")
    @Test fun tabletClearLight() = renderClear(Scene.Tablet, "light")

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night")
    @Test fun tabletClearDark() = renderClear(Scene.Tablet, "dark")

    // The tip's demo phone (TipNowPlayingScenes.RatingClearDemo), frames along its script.
    @Config(qualifiers = "zh-rCN-w411dp-h891dp-notnight")
    @Test fun tipLight() = renderTip("light")

    @Config(qualifiers = "zh-rCN-w411dp-h891dp-night")
    @Test fun tipDark() = renderTip("dark")

    private fun renderTip(theme: String) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", dir != null)
        dir!!.mkdirs()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    com.gpo.yoin.ui.tips.TipIllustration(
                        tip = com.gpo.yoin.ui.home.HomeBubbleTip.ClearRating,
                        playing = true,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
        var at = 0L
        for ((ms, shot) in listOf(800L to "1-rest", 1_900L to "2-held", 3_200L to "3-zero", 4_100L to "4-over", 5_600L to "5-cleared")) {
            rule.mainClock.advanceTimeBy(ms - at)
            at = ms
            save(dir, "tip-clear-rating-$theme-zh-$shot")
        }
    }

    private enum class Scene(
        val id: String,
        val width: Int,
        val height: Int,
        val presentation: NowPlayingPresentation,
        val top: Int,
        val bottom: Int,
    ) {
        Phone("phone-393x852", 393, 852, NowPlayingPresentation.Phone, 32, 24),
        Land("land-915x412", 915, 412, NowPlayingPresentation.Landscape, 24, 16),
        Tablet("tablet-800x1280", 800, 1280, NowPlayingPresentation.Enlarged, 24, 24),
    }

    private fun renderClear(scene: Scene, theme: String) {
        val dir = setUp(scene, sing = false) ?: return
        val name = "column-${scene.id}-$theme-zh-clear"
        save(dir, "$name-1-rest")
        val bar = rule.onNode(ratingBar)
        bar.performTouchInput { down(Offset(centerX, height * 0.4f)) }
        rule.mainClock.advanceTimeBy(32L)
        bar.performTouchInput { moveTo(Offset(centerX, height * 0.75f)) }
        // The heart on its way into the clear button.
        rule.mainClock.advanceTimeBy(96L)
        save(dir, "$name-2-dragging-morph")
        rule.mainClock.advanceTimeBy(1_200L)
        save(dir, "$name-3-dragging")
        bar.performTouchInput { moveTo(Offset(centerX, height + 30.dp.toPx())) }
        rule.mainClock.advanceTimeBy(1_200L)
        save(dir, "$name-4-over-clear")
        bar.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(2_000L)
        save(dir, "$name-5-cleared")
    }

    private val ratingBar = SemanticsMatcher("the rating bar") {
        it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.let { info -> info.range == 0f..10f } == true
    }

    private fun render(scene: Scene, theme: String, sing: Boolean) {
        val dir = setUp(scene, sing) ?: return
        save(dir, "column-${scene.id}-$theme-zh-${if (sing) "rest-sing" else "rest"}")
    }

    private fun setUp(scene: Scene, sing: Boolean): File? {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", dir != null)
        dir!!.mkdirs()
        rule.mainClock.autoAdvance = false
        val enlarged = scene.presentation == NowPlayingPresentation.Enlarged
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = scene.width, heightDp = scene.height) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(top = scene.top.dp, bottom = scene.bottom.dp),
                    ) {
                        val singUi = if (sing) {
                            NowPlayingSingUi(
                                mode = SingMode.Ready,
                                vocalLevel = VocalLevel(0.12f),
                                isSupported = true,
                                onEnter = {},
                                onExit = {},
                                onSetVocalLevel = {},
                            )
                        } else {
                            null
                        }
                        CompositionLocalProvider(LocalNowPlayingSing provides singUi) {
                            NowPlayingScreen(
                                uiState = playing(),
                                positionMs = { 147_000L },
                                bufferedMs = { 180_000L },
                                hasAudioSpectrum = false,
                                onTogglePlayPause = {},
                                onSkipNext = {},
                                onSkipPrevious = {},
                                onSeek = {},
                                onRatingChange = {},
                                onToggleFavorite = {},
                                onAddCurrentToPlaylist = {},
                                onSkipToQueueItem = {},
                                aboutUiState = AboutUiState.Ready(emptyList()),
                                stageMode = NowPlayingStageMode.Compact,
                                detailPage = NowPlayingDetailPage.About,
                                presentation = scene.presentation,
                                enlarged = if (enlarged) nowPlayingEnlargedSpec(scene.width.dp) else null,
                                topBarAction = if (enlarged) {
                                    { PanelToggleButton(fullscreen = true, onClick = {}) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(3_000L)
        return dir
    }

    private fun save(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        Goldens.saveRender(bitmap, File(dir, "$name.png"), "RatingColumn/$name")
    }

    private fun playing() = NowPlayingUiState.Playing(
        songTitle = "东京晚安",
        artist = "子午线",
        albumName = "玻璃果园",
        coverArtUrl = null,
        isPlaying = true,
        durationMs = 240_000L,
        songId = "subsonic:1",
        rating = 8.4f,
        isStarred = true,
        lyrics = (0 until 8).map { LyricLine(startMs = it * 18_000L + 30_000L, text = "纸灯笼，带我回家 $it") },
        showLyricsTranslation = false,
        lyricsActionInFlight = null,
        lyricsLoading = false,
        queue = listOf(QueueItem("1", "东京晚安", "子午线", null)),
        currentQueueIndex = 0,
        playMode = PlayMode.RepeatAll,
        albumId = "a1",
        artistId = "ar1",
        activityContext = ActivityContext.Album(albumId = "a1", albumName = "玻璃果园"),
    )
}
