package com.gpo.yoin.ui.nowplaying

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.MainActivity
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.detail.AlbumDetailActivity
import com.gpo.yoin.ui.detail.ArtistDetailActivity
import com.gpo.yoin.ui.detail.BlendDetailActivity
import com.gpo.yoin.ui.detail.PlaylistDetailActivity
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import kotlin.math.abs

/**
 * Focus v15 is the focus every layout hands over to (device check 2026-12-05: a near-square 673 × 800
 * window still showed the old focus, its stage never engaged): the phone, the enlarged column
 * (tablets in portrait, near-square windows, where the stage caps its cover at half the height so the
 * lyrics keep their room) and the two columns all compose the stage when focused.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusInkStageLayoutTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(qualifiers = "w411dp-h914dp")
    fun should_insetCoverLess_whenPortraitHasTimedLyrics() {
        setPlayer(411, 914, NowPlayingPresentation.Phone, enlarged = false)
        rule.runOnIdle { assertEquals(0.05f, host.portraitInsetFraction, 0.001f) }
        rule.onNodeWithTag(FocusInkStageTag).assertExists()
        rule.runOnIdle { assertEquals(0f, host.aboutShown, 0f) }
    }

    @Test
    @Config(qualifiers = "w673dp-h800dp")
    fun should_handFocusToTheStage_when_aNearSquareWindow() {
        setPlayer(673, 800, NowPlayingPresentation.Enlarged, enlarged = true)
        rule.onNodeWithTag(FocusInkStageTag).assertExists()
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun should_handFocusToTheStage_when_aTabletInPortrait() {
        setPlayer(800, 1280, NowPlayingPresentation.Enlarged, enlarged = true)
        rule.onNodeWithTag(FocusInkStageTag).assertExists()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun should_handFocusToTheStage_when_twoColumns() {
        setPlayer(1280, 800, NowPlayingPresentation.DualPane, enlarged = false)
        rule.onNodeWithTag(FocusInkStageTag).assertExists()
    }

    @Test
    @Config(qualifiers = "w915dp-h412dp")
    fun should_useTheFloatingCover_whenLandscapeLyricsHaveNoTimestamps() {
        val plain = playing().lyrics.map { it.copy(startMs = null) }
        setPlayer(915, 412, NowPlayingPresentation.Landscape, enlarged = false, lyrics = plain)
        rule.runOnIdle {
            assertEquals(0f, host.lyricsLaid, 0f)
            assertEquals(0f, host.portraitInsetFraction, 0f)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp")
    fun should_insetCover_whenPortraitLyricsHaveNoTimestamps() {
        val plain = playing().lyrics.map { it.copy(startMs = null) }
        setPlayer(411, 914, NowPlayingPresentation.Phone, enlarged = false, lyrics = plain)
        rule.onNodeWithTag(FocusInkStageTag).assertExists()
        rule.runOnIdle {
            assertEquals(1f, host.lyricsLaid, 0f)
            assertEquals(0.08f, host.portraitInsetFraction, 0.001f)
            assertEquals(1f, host.aboutShown, 0.001f)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp")
    fun should_insetCover_whenPortraitHasNoLyrics() {
        setPlayer(411, 914, NowPlayingPresentation.Phone, enlarged = false, lyrics = emptyList())
        rule.onNodeWithTag(FocusInkStageTag).assertExists()
        rule.runOnIdle {
            assertEquals(1f, host.lyricsLaid, 0f)
            assertEquals(0.08f, host.portraitInsetFraction, 0.001f)
            assertEquals(1f, host.aboutShown, 0.001f)
        }
    }

    /**
     * Turning the window over swaps the layouts under the stage. The stage must stay composed through it: once
     * dropped, it comes back at rest and plays its whole entry over the new window, the lyrics unreadable meanwhile.
     */
    @Test
    @Config(qualifiers = "w914dp-h914dp")
    fun should_keepTheStage_when_theWindowTurnsInFocus() {
        var turned by mutableStateOf(false)
        val seen = mutableListOf<Boolean>()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Frame(if (turned) 914 else 411, if (turned) 411 else 914) {
                SideEffect { seen += host.eligible }
                host.eligible
                Player(if (turned) NowPlayingPresentation.Landscape else NowPlayingPresentation.Phone)
            }
        }
        rule.mainClock.advanceTimeBy(3_000L)
        for (landscape in listOf(true, false)) {
            rule.runOnIdle {
                assertTrue(host.eligible)
                seen.clear()
                turned = landscape
            }
            rule.mainClock.advanceTimeBy(3_000L)
            rule.runOnIdle {
                assertFalse("the stage was dropped turning to landscape=$landscape: $seen", false in seen)
                assertTrue(host.eligible)
                assertEquals(landscape, host.twoColumn)
            }
        }
    }

    /** A phone turned to landscape and back while in Focus stays in Focus: with timed lyrics, untimed ones and none. */
    @Test
    @Config(qualifiers = "w914dp-h914dp")
    fun should_stayInFocus_when_aPhoneTurnsAndTurnsBack() = turnAndBack(411, 914)

    @Test
    @Config(qualifiers = "w640dp-h640dp")
    fun should_stayInFocus_when_aSmallPhoneTurnsAndTurnsBack() = turnAndBack(360, 640)

    private fun turnAndBack(short: Int, long: Int) {
        var turned by mutableStateOf(false)
        var lyrics by mutableStateOf(playing().lyrics)
        var mode by mutableStateOf(NowPlayingStageMode.Immersive)
        val asked = mutableListOf<NowPlayingStageMode>()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Frame(if (turned) long else short, if (turned) short else long) {
                // (as the app hosts the player: the leaving layout meets the turned window too, where Focus may not fit it)
                SharedTransitionLayout(Modifier.size(if (turned) long.dp else short.dp, if (turned) short.dp else long.dp)) {
                    Player(
                        if (turned) NowPlayingPresentation.Landscape else NowPlayingPresentation.Phone,
                        lyrics = lyrics,
                        stageMode = mode,
                        onStageModeChange = {
                            asked += it
                            mode = it
                        },
                    )
                }
            }
        }
        for ((what, set) in listOf(
            "timed lyrics" to playing().lyrics,
            "untimed lyrics" to playing().lyrics.map { it.copy(startMs = null) },
            "no lyrics" to emptyList(),
        )) {
            rule.runOnIdle { lyrics = set }
            rule.mainClock.advanceTimeBy(3_000L)
            for (landscape in listOf(true, false)) {
                rule.runOnIdle { turned = landscape }
                rule.mainClock.advanceTimeBy(3_000L)
                rule.runOnIdle {
                    assertEquals("$what, landscape=$landscape: Focus was left", emptyList<NowPlayingStageMode>(), asked)
                    assertEquals(NowPlayingStageMode.Immersive, mode)
                    assertTrue("$what, landscape=$landscape: no stage", host.eligible)
                    assertEquals(landscape, host.twoColumn)
                }
            }
        }
    }

    /**
     * Tablet check at 640 x 360 dp: the swap's container shrank from the old window's height, so the player hung
     * centred out of the turned window, and a density change on the way left its reported places there. The
     * lyrics must be laid out inside the new window from its first frames.
     */
    @Test
    @Config(qualifiers = "w914dp-h914dp")
    fun should_reportTheLyricsInsideTheWindow_when_theWindowTurnsInFocus() {
        var turned by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Frame(if (turned) 914 else 411, if (turned) 411 else 914) {
                // (as the app hosts the player: the pill morphs into its cover; the frame alone keeps its size)
                SharedTransitionLayout(Modifier.size(if (turned) 914.dp else 411.dp, if (turned) 411.dp else 914.dp)) {
                    Player(if (turned) NowPlayingPresentation.Landscape else NowPlayingPresentation.Phone)
                }
            }
        }
        rule.mainClock.advanceTimeBy(3_000L)
        rule.runOnIdle { turned = true }
        val tops = mutableListOf<Float>()
        repeat(60) {
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle { if (host.twoColumn) tops += host.lyricsTop }
        }
        assertTrue("the two columns were laid out", tops.isNotEmpty())
        // (the swap scales in from 0.88 round the middle: at most a few dp off its place)
        assertTrue("the lyrics were off their place: $tops", tops.all { abs(it - tops.last()) < 60f })
    }

    /** Every window that hosts Now Playing turns in place: recreated, it would play Focus's entry again. */
    @Test
    fun should_handleATurnThemselves_when_windowsHostNowPlaying() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val turn = ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_SCREEN_SIZE or
            ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_DENSITY
        for (activity in listOf(
            MainActivity::class.java,
            AlbumDetailActivity::class.java,
            ArtistDetailActivity::class.java,
            PlaylistDetailActivity::class.java,
            BlendDetailActivity::class.java,
        )) {
            val info = context.packageManager.getActivityInfo(ComponentName(context, activity), 0)
            assertEquals(activity.simpleName, turn, info.configChanges and turn)
        }
    }

    private val host = FocusInkHost()

    private fun setPlayer(
        width: Int,
        height: Int,
        presentation: NowPlayingPresentation,
        enlarged: Boolean,
        lyrics: List<LyricLine> = playing().lyrics,
    ) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Frame(width, height) {
                Player(presentation, if (enlarged) nowPlayingEnlargedSpec(width.dp) else null, lyrics)
            }
        }
        rule.mainClock.advanceTimeBy(3_000L)
        // The controls use Android uptime for inactivity and Compose time for the spring.
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        rule.mainClock.advanceTimeBy(5_000L)
    }

    @Composable
    private fun Player(
        presentation: NowPlayingPresentation,
        enlarged: NowPlayingEnlargedSpec? = null,
        lyrics: List<LyricLine> = playing().lyrics,
        stageMode: NowPlayingStageMode = NowPlayingStageMode.Immersive,
        onStageModeChange: (NowPlayingStageMode) -> Unit = {},
    ) {
        NowPlayingScreen(
            uiState = playing().copy(lyrics = lyrics),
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
            stageMode = stageMode,
            onStageModeChange = onStageModeChange,
            detailPage = NowPlayingDetailPage.Lyrics,
            presentation = presentation,
            enlarged = enlarged,
        )
    }

    @Composable
    private fun Frame(width: Int, height: Int, content: @Composable () -> Unit) {
        YoinTheme {
            ProvidePreviewWindow(widthDp = width, heightDp = height) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(top = 24.dp, bottom = 16.dp),
                ) { CompositionLocalProvider(LocalFocusInkHost provides host) { content() } }
            }
        }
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
        lyrics = listOf(
            "Hold on to the afterglow", "Paper lanterns, carry me home", "I folded the evening into paper lanterns",
            "Let them drift where the harbor meets the sky", "Every word a place where you and I",
        ).mapIndexed { i, text -> LyricLine(startMs = i * 18_000L + 30_000L, text = text) },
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
