package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The rating leaves Focus whole, past the edge of its slot; once unseen it must take no touches from the cover there. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusRatingTouchTest {

    @get:Rule
    val rule = createComposeRule()

    private val stages = mutableListOf<NowPlayingStageMode>()
    private var hearts = 0
    private var ratings = 0
    private var mode by mutableStateOf(NowPlayingStageMode.Compact)

    // The player's host drives the stage in the app; here it is set by hand.
    private val stage = NowPlayingStageProgress(0f, 0f)

    @Test
    @Config(qualifiers = "en-w412dp-h892dp")
    fun should_leaveFocusFromAnywhereOnTheCover_when_portrait() {
        show(412, 892, NowPlayingPresentation.Phone, lyrics = true)
        assertCoverAnswersEverywhere(StageCoverTag)
    }

    // No lyrics: the cover grows across the window, under where the rating stood.
    @Test
    @Config(qualifiers = "en-w1280dp-h800dp-land")
    fun should_leaveFocusFromAnywhereOnTheCover_when_landscapeWithoutLyrics() {
        show(1280, 800, NowPlayingPresentation.DualPane, lyrics = false)
        assertCoverAnswersEverywhere(TwoColumnCoverTag)
    }

    @Test
    @Config(qualifiers = "en-w915dp-h412dp-land")
    fun should_leaveFocusFromAnywhereOnTheCover_when_lowLandscapeWithoutLyrics() {
        show(915, 412, NowPlayingPresentation.Landscape, lyrics = false)
        assertCoverAnswersEverywhere(TwoColumnCoverTag)
    }

    @Test
    fun should_notJump_when_theLyricsPageOpensWhileFocusLeaves() {
        fun shift(focus: Float, page: Float) = ratingShift(focus, page, margin = 24f, column = 56f, slide = 72f)
        // Each alone is what it was.
        assertEquals(24f - 56f, shift(1f, 0f), 1e-3f)
        assertEquals(72f * 0.4f, shift(0f, 0.4f), 1e-3f)
        assertEquals(0f, ratingWhole(0f, 0f), 0f)
        assertEquals(1f, ratingWhole(0.3f, 0f), 0f)
        assertEquals(0f, ratingWhole(0f, 0.3f), 0f)
        // Focus on its way out at .3 as the page starts, both ways round, in steps of a hundredth.
        for ((from, to) in listOf(0f to 1f, 1f to 0f)) {
            var last: Float? = null
            for (i in 0..100) {
                val t = from + (to - from) * i / 100f
                val now = shift(focus = 0.3f * (1f - t), page = t)
                last?.let { assertTrue("a step of ${now - it} dp at $t", abs(now - it) < 3f) }
                last = now
            }
        }
    }

    private fun assertCoverAnswersEverywhere(tag: String) {
        // at rest the heart and the bar do answer, so the counts below mean something
        val rest = rule.onNodeWithTag(tag).getBoundsInRoot()
        val heartX = if (tag == StageCoverTag) 412f - 24f - 28f else rest.right.value + 68f - 28f
        tap(heartX, rest.top.value + 60f)
        assertTrue("the bar does not answer at rest", ratings > 0)
        ratings = 0
        stages.clear()

        mode = NowPlayingStageMode.Immersive
        for (i in 1..10) {
            rule.runOnIdle { stage.immersiveDriver = { i / 10f } }
            rule.mainClock.advanceTimeByFrame()
        }
        rule.mainClock.advanceTimeBy(3_000L)
        val cover: DpRect = rule.onNodeWithTag(tag).getBoundsInRoot()
        assertTrue("the cover did not grow or move: $rest, $cover", cover != rest)
        val dead = mutableListOf<String>()
        for (y in listOf(0.1f, 0.5f, 0.9f)) {
            var x = cover.left.value + 6f
            while (x < cover.right.value - 4f) {
                val at = cover.top.value + (cover.bottom - cover.top).value * y
                stages.clear()
                tap(x, at)
                if (stages != listOf(NowPlayingStageMode.Compact)) dead += "($x, $at)"
                x += 18f
            }
        }
        assertTrue("no answer at $dead on $cover", dead.isEmpty())
        assertEquals("hearts", 0, hearts)
        assertEquals("ratings", 0, ratings)
    }

    private fun tap(x: Float, y: Float) {
        rule.onRoot().performTouchInput { click(Offset(x.dp.toPx(), y.dp.toPx())) }
        // past the double tap's wait
        rule.mainClock.advanceTimeBy(600L)
    }

    private fun show(width: Int, height: Int, presentation: NowPlayingPresentation, lyrics: Boolean) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    NowPlayingScreen(
                        uiState = playing(lyrics),
                        positionMs = { 97_000L },
                        bufferedMs = { 180_000L },
                        hasAudioSpectrum = false,
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onSeek = {},
                        onRatingChange = { ratings++ },
                        onToggleFavorite = { hearts++ },
                        onAddCurrentToPlaylist = {},
                        onSkipToQueueItem = {},
                        stageMode = mode,
                        stageProgress = stage,
                        onStageModeChange = { stages += it },
                        detailPage = NowPlayingDetailPage.Lyrics,
                        presentation = presentation,
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(3_000L)
    }

    private fun playing(lyrics: Boolean) = NowPlayingUiState.Playing(
        songTitle = "Lantern",
        artist = "Ezra Collective",
        albumName = "Harbour",
        coverArtUrl = null,
        isPlaying = true,
        durationMs = 240_000L,
        songId = "s0",
        rating = 8f,
        isStarred = true,
        lyrics = if (lyrics) List(12) { LyricLine(startMs = it * 18_000L + 3_000L, text = "Carry me home, line ${it + 1}") } else emptyList(),
        showLyricsTranslation = false,
        lyricsActionInFlight = null,
        lyricsLoading = false,
        queue = emptyList(),
        currentQueueIndex = 0,
        playMode = PlayMode.RepeatAll,
        albumId = "a1",
        artistId = "ar1",
        activityContext = ActivityContext.Album(albumId = "a1", albumName = "Harbour"),
    )
}
