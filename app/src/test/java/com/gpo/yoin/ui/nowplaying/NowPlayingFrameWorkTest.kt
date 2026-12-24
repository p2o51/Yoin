@file:OptIn(InternalComposeTracingApi::class)

package com.gpo.yoin.ui.nowplaying

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.component.ThinkingDots
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import com.gpo.yoin.ui.theme.YoinTheme
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/**
 * What one frame of a move in the player may recompose. Values that change on every frame are read where they are laid
 * out and drawn; read in the player's own composition they recomposed a whole page or a whole form each time.
 */
@RunWith(RobolectricTestRunner::class)
class NowPlayingFrameWorkTest {

    @get:Rule
    val rule = createComposeRule()

    private val recomposed = mutableListOf<String>()
    private var tracing = false

    private var mode by mutableStateOf(NowPlayingStageMode.Compact)
    private var page by mutableStateOf(NowPlayingDetailPage.Lyrics)
    private var playing by mutableStateOf(true)
    private var pose by mutableFloatStateOf(0f)
    private var detail by mutableFloatStateOf(0f)
    private val stage = NowPlayingStageProgress(0f, 0f)
    private val host = FocusInkHost()

    @After
    fun stopTracing() = Composer.setTracer(null)

    // (SDK 26: without the ink's shaders the stage leaves [FocusInkHost.armed] and drivesFocus as they are set here)
    @Test
    @Config(sdk = [26], qualifiers = "en-w412dp-h915dp-mdpi")
    fun portraitFocus_doesNotRecomposeThePage_everyFrame() {
        show(412, 915, NowPlayingPresentation.Phone)
        mode = NowPlayingStageMode.Immersive
        pose = 0.1f
        settle()
        val wayIn = during(listOf(0.2f, 0.3f, 0.4f, 0.5f, 0.6f, 0.7f)) { pose = it }
        pose = 1f
        settle()
        // the controls step away
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        rule.mainClock.advanceTimeBy(5_000L)
        mode = NowPlayingStageMode.Compact
        pose = 0.9f
        rule.mainClock.advanceTimeBy(64L)
        val wayOut = during(listOf(0.8f, 0.7f, 0.6f, 0.5f, 0.4f, 0.3f)) { pose = it }
        // once, where the ink takes the page over
        assertTrue("the page recomposed ${wayIn.pages()} times on the way in", wayIn.pages() <= 1)
        assertEquals("the page recomposed on the way out", 0, wayOut.pages())
    }

    @Test
    @Config(qualifiers = "en-w1280dp-h800dp-land-mdpi")
    fun leftPage_recomposesNoneOfTheForm_whileItOpens() {
        show(1280, 800, NowPlayingPresentation.DualPane, shelf = true)
        page = NowPlayingDetailPage.Note
        mode = NowPlayingStageMode.Expanded
        rule.runOnIdle { detail = 0.05f }
        settle()
        assertNone("left page", during(listOf(0.1f, 0.2f, 0.3f, 0.4f, 0.5f, 0.6f)) { detail = it })
    }

    @Test
    @Config(qualifiers = "en-w915dp-h412dp-land-mdpi")
    fun actionRow_recomposesNoneOfTheForm_whileItFolds() {
        show(915, 412, NowPlayingPresentation.Landscape)
        assertFoldQuiet()
    }

    @Test
    @Config(qualifiers = "en-w1280dp-h800dp-land-mdpi")
    fun lyricKeys_recomposeNoneOfTheForm_whileTheyFold() {
        show(1280, 800, NowPlayingPresentation.DualPane, shelf = true)
        assertFoldQuiet()
    }

    private fun assertFoldQuiet() {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        // up to the frame the row starts to fold in
        var guard = 0
        while (frame().isEmpty() && guard++ < 400) Unit
        assertTrue("the tools never went idle", guard < 400)
        rule.mainClock.advanceTimeBy(64L)
        // (the keys themselves go idle once, on the way)
        assertNone("fold", List(8) { frame() }.flatten().filter { "NowPlayingScreen.kt" in it })
    }

    @Test
    @Config(qualifiers = "en-w412dp-h915dp-mdpi")
    fun titleStretch_recomposesNoneOfThePage() {
        show(412, 915, NowPlayingPresentation.Phone)
        playing = false
        rule.mainClock.advanceTimeBy(64L)
        // (the transport's keys are their own: the pill grows with its word)
        assertNone("stretch", List(8) { frame() }.flatten().filter { "NowPlayingScreen.kt" in it })
    }

    @Test
    fun thinkingDots_blinkWithoutRecomposing() {
        trace()
        rule.mainClock.autoAdvance = false
        rule.setContent { YoinTheme { ThinkingDots(Color.Black) } }
        rule.mainClock.advanceTimeBy(300L)
        assertNone("dots", List(12) { frame() }.flatten())
    }

    /** How often the portrait page's own body is in it. */
    private fun List<String>.pages() = count { it.startsWith("com.gpo.yoin.ui.nowplaying.CompactPlayingContent.<anonymous> (") }

    private fun assertNone(what: String, seen: List<String>) {
        assertEquals("recomposed: $what", emptyList<String>(), seen.distinct())
    }

    private fun settle() = rule.mainClock.advanceTimeBy(1_500L)

    private fun during(at: List<Float>, set: (Float) -> Unit): List<String> = at.flatMap {
        rule.runOnIdle { set(it) }
        frame()
    }

    private fun frame(): List<String> {
        recomposed.clear()
        tracing = true
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        tracing = false
        return recomposed.toList()
    }

    private fun trace() = Composer.setTracer(
        object : CompositionTracer {
            override fun isTraceInProgress() = tracing

            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                recomposed += info
            }

            override fun traceEventEnd() = Unit
        },
    )

    private fun show(width: Int, height: Int, presentation: NowPlayingPresentation, shelf: Boolean = false) {
        trace()
        rule.mainClock.autoAdvance = false
        // The stage has its song ready, as at rest in the app: the list keeps its size and hands over.
        host.armed = true
        host.drivesFocus = true
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    CompositionLocalProvider(LocalFocusInkHost provides host) { Player(presentation, shelf) }
                }
            }
            LaunchedEffect(Unit) {
                snapshotFlow { detail }.collect(stage::snapDetail)
            }
        }
        rule.mainClock.advanceTimeBy(1_000L)
        // The ink's shaders do not run here: its pose is set by hand.
        rule.runOnIdle { stage.immersiveDriver = { pose } }
        // The cover's inks are worked out on another thread: they are in before any frame is counted.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            rule.waitUntil(10_000L) {
                rule.mainClock.advanceTimeByFrame()
                host.keyInks != null
            }
        }
        settle()
    }

    @Composable
    private fun Player(presentation: NowPlayingPresentation, shelf: Boolean) {
        NowPlayingScreen(
            uiState = playing(playing),
            positionMs = { 97_000L },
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
            stageMode = mode,
            stageProgress = stage,
            detailPage = page,
            presentation = presentation,
            shelf = if (shelf) Shelf else null,
        )
    }

    private fun playing(isPlaying: Boolean) = if (isPlaying) Song else Paused

    private companion object {
        val Shelf = NowPlayingShelf(hintShownFor = null, claimHint = { false }, onAboutAtRest = {})
        val Song = NowPlayingUiState.Playing(
            songTitle = "Lantern",
            artist = "Ezra Collective",
            albumName = "Harbour",
            coverArtUrl = null,
            isPlaying = true,
            durationMs = 240_000L,
            songId = "s0",
            rating = 8f,
            isStarred = true,
            lyrics = List(12) { LyricLine(startMs = it * 18_000L + 3_000L, text = "Carry me home, line ${it + 1}") },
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
        val Paused = Song.copy(isPlaying = false)
    }
}
