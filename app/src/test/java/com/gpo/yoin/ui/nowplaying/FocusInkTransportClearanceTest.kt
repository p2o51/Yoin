package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.focusink.FocusControlsDim
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkParams
import com.gpo.yoin.ui.nowplaying.focusink.FocusSongClock
import com.gpo.yoin.ui.nowplaying.focusink.FocusSpineMinWindow
import com.gpo.yoin.ui.nowplaying.focusink.FocusTextMeasure
import com.gpo.yoin.ui.nowplaying.focusink.focusActiveSize
import com.gpo.yoin.ui.nowplaying.focusink.focusLayoutLines
import com.gpo.yoin.ui.nowplaying.focusink.focusLineBox
import com.gpo.yoin.ui.nowplaying.focusink.focusLineStates
import com.gpo.yoin.ui.nowplaying.focusink.focusLyricCut
import com.gpo.yoin.ui.nowplaying.focusink.focusStageGeometry
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Device check of 554548bdc (1600 × 1900 @ 380, ~673 × 800 dp): the ink lyric block ran over the
 * transport while it showed. Like on the phone, the lyrics must end above the PAUSE row while the
 * controls are visible. Composes the real layout with a stage host, takes what it reports (where the
 * transport starts, the title, the list's top) and runs the stage's own line layout against it, over a
 * stretch of the song with wrapping lines.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusInkTransportClearanceTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(qualifiers = "w673dp-h800dp")
    fun should_endTheInkLyricsAboveTheTransport_when_aNearSquareWindowShowsTheControls() {
        // the big-cover square (owner, round 6): its two lines may give way to the controls while they show
        check(673, 800, NowPlayingPresentation.Enlarged, enlarged = true, twoLinesWithControls = false)
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun should_endTheInkLyricsAboveTheTransport_when_aTabletInPortraitShowsTheControls() {
        check(800, 1280, NowPlayingPresentation.Enlarged, enlarged = true)
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp")
    fun should_endTheInkLyricsAboveTheTransport_when_aPhoneShowsTheControls() {
        check(411, 914, NowPlayingPresentation.Phone, enlarged = false)
    }

    private fun check(
        width: Int,
        height: Int,
        presentation: NowPlayingPresentation,
        enlarged: Boolean,
        twoLinesWithControls: Boolean = true,
    ) {
        val host = FocusInkHost()
        var density = 1f
        rule.mainClock.autoAdvance = false
        rule.setContent {
            density = LocalDensity.current.density
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(top = 24.dp, bottom = 16.dp)) {
                        CompositionLocalProvider(LocalFocusInkHost provides host) {
                            NowPlayingScreen(
                                uiState = playing(),
                                positionMs = { 20_000L },
                                bufferedMs = { 0L },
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
                                stageMode = NowPlayingStageMode.Immersive,
                                detailPage = NowPlayingDetailPage.Lyrics,
                                presentation = presentation,
                                enlarged = if (enlarged) nowPlayingEnlargedSpec(width.dp) else null,
                            )
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(3_000L)
        assertTrue("the stage takes this layout", host.eligible)
        assertEquals("the controls show (no idle count runs on Robolectric's still clock)", 1f, host.controlsShown, 0f)

        val play = rule.onAllNodesWithTag(TransportPlayTag, useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(play.isNotEmpty())
        val playTop = play.minOf { it.boundsInRoot.top } / density
        // root dp throughout (the stage's own origin cancels out of every comparison here)
        val controlsTop = host.controlsTop / density
        assertTrue("reported transport top $controlsTop is not below the PAUSE row's top $playTop", controlsTop <= playTop + 0.5f)

        val col = host.lyricColumn
        val geo = focusStageGeometry(
            widthDp = width.toFloat(),
            heightDp = height.toFloat(),
            twoColumn = false,
            lyricLeftDp = col.first,
            lyricWidthDp = col.second,
            controlsTopDp = controlsTop,
            titleTopDp = host.titleTop / density,
            lyricsTopDp = host.lyricsTop / density,
            lyricsBottomDp = Float.NaN,
            appCoverRightDp = 0f,
            appCoverBottomDp = 0f,
            coverInsetDp = host.portraitInsetFraction * height,
        )
        val frame = geo.frame
        // the size the stage sets there (a portrait phone's is smaller)
        val size = focusActiveSize(frame.lyricWidth, portraitPhone = width < FocusSpineMinWindow && height > width).toFloat()
        val measure = FocusTextMeasure { it.length * size * 0.5f }
        val laid = focusLayoutLines(texts, frame.lyricWidth, size, measure)
        assertTrue("some lines wrap to two rows", laid.any { it.rows.size >= 2 })
        val metrics = laid.map { it.metric }
        val clock = object : FocusSongClock {
            override val lineCount = texts.size
            override fun startSec(i: Int) = i * 5.0
        }
        val pad = FocusInkParams.Pad.toFloat()
        var t = 0.0
        while (t < texts.size * 5.0) {
            var fullyShown = 0
            for (line in focusLineStates(clock, metrics, frame, t)) {
                if (line.rel <= -2) continue
                val box = focusLineBox(line, metrics[line.index], frame, density)
                val top = box[1] + pad * line.scale
                val bottom = box[1] + box[3] - pad * line.scale
                var y = top
                var whole = true
                while (y <= bottom) {
                    val a = focusLyricCut(y, frame, host.controlsShown)
                    // YOI-47 (51): under the shown controls the lines are dimmed (not cut), so the keys read clearly
                    if (a > 1f - FocusControlsDim + 0.01f) {
                        assertTrue(
                            "t=$t line ${line.index}: ink at y=$y with alpha $a, ${playTop - y} dp above the PAUSE row",
                            y <= playTop - FocusInkParams.LyricCutGap.toFloat() + 0.5f,
                        )
                    }
                    // a long current line's last row may reach into the fade's soft start; where the lines
                    // may give way to the controls, count them as the controls hide (and above the title)
                    val shown = if (twoLinesWithControls) a else focusLyricCut(y, frame, 0f)
                    if (shown < 0.85f || y > host.titleTop / density) whole = false
                    y += 1f
                }
                if (whole) fullyShown++
            }
            // settled (a second into a line, past the first): the line just sung and the current one shown
            if (t >= 5.0 && t % 5.0 >= 4.0) {
                assertTrue("t=$t: the window still shows two lines in full ($fullyShown)", fullyShown >= 2)
            }
            t += 0.25
        }
    }

    private val texts = (0 until 16).map {
        if (it % 3 == 1) "Letters records and ash on linoleum, the beginning of every road $it" else "Letters records and ash $it"
    }

    private fun playing() = NowPlayingUiState.Playing(
        songTitle = "Goodnight, Tokyo",
        artist = "The Meridians",
        albumName = "Glass Orchard",
        coverArtUrl = null,
        isPlaying = true,
        durationMs = 240_000L,
        songId = "subsonic:1",
        rating = 8.4f,
        isStarred = true,
        lyrics = texts.mapIndexed { i, text -> LyricLine(startMs = i * 5_000L, text = text) },
        showLyricsTranslation = false,
        lyricsActionInFlight = null,
        lyricsLoading = false,
        queue = listOf(QueueItem("1", "Goodnight, Tokyo", "The Meridians", null)),
        currentQueueIndex = 0,
        playMode = PlayMode.RepeatAll,
        albumId = "a1",
        artistId = "ar1",
        activityContext = ActivityContext.None,
    )
}
