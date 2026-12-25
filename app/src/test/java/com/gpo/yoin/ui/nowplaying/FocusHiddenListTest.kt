package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * While Focus's ink stands in for the lyric list, the list isn't drawn. It must still be there for TalkBack, line for
 * line in the same places, and be back in the picture with the first of its share (Focus closing).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusHiddenListTest {

    @get:Rule
    val rule = createComposeRule()

    private val host = FocusInkHost()
    private var shown = 1f
    private var progress = 0f

    @Test
    @Config(qualifiers = "en-w412dp-h892dp-notnight-mdpi")
    fun should_keepTheListForTalkBack_andBringItBack_inPortrait() = check(412, 892, NowPlayingPresentation.Phone)

    @Test
    @Config(qualifiers = "en-w1280dp-h800dp-land-notnight-mdpi")
    fun should_keepTheListForTalkBack_andBringItBack_inTwoColumns() = check(1280, 800, NowPlayingPresentation.DualPane)

    private fun check(width: Int, height: Int, presentation: NowPlayingPresentation) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        CompositionLocalProvider(LocalFocusInkHost provides host) { Player(presentation) }
                        LaunchedEffect(Unit) {
                            while (true) {
                                withFrameNanos {
                                    host.listShown = shown
                                    host.stageProgress = progress
                                }
                                // back in line behind the stage, whose own step (it never gets a cover here) would undo this
                                yield()
                            }
                        }
                    }
                }
            }
        }
        repeat(90) { run() }
        val atRest = rows()
        assertTrue("the list has its lines: $atRest", atRest.size >= 3)
        val area = atRest.map { it.second }.reduce { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
        val before = picture()

        shown = 0f
        progress = 1f
        repeat(3) { run() }
        assertEquals("what TalkBack reads", atRest, rows())
        val hidden = picture()
        assertTrue("the list is out of the picture", changed(before, hidden, area) > 200)

        // on the way out the list is drawn again some frames before its share starts: then it shows with it at once
        progress = 0.5f
        repeat(3) { run() }
        assertEquals("nothing of it before its share", 0, changed(hidden, picture(), area))
        progress = 0.24f
        shown = 0.5f
        run()
        assertTrue("the list is back at once", changed(hidden, picture(), area) > 200)
        shown = 1f
        progress = 0f
        repeat(3) { run() }
        assertEquals(atRest, rows())
        assertEquals("the picture is the one before", 0, changed(before, picture(), area))
    }

    private fun run() {
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun rows(): List<Pair<String, Rect>> =
        rule.onAllNodes(SemanticsMatcher("a lyric line") { node -> text(node.config.getOrNull(SemanticsProperties.Text)).startsWith(Line) }, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { text(it.config.getOrNull(SemanticsProperties.Text)) to it.boundsInRoot }

    private fun text(parts: List<CharSequence>?) = parts?.joinToString("").orEmpty()

    /** (The first capture after a change can still be the drawing before it: it asks for the new one.) */
    private fun picture(): Bitmap {
        rule.onRoot().captureToImage()
        return rule.onRoot().captureToImage().asAndroidBitmap()
    }

    /** How many pixels of [area] differ by more than the background's own slow drift. */
    private fun changed(a: Bitmap, b: Bitmap, area: Rect): Int {
        var n = 0
        for (y in area.top.toInt().coerceAtLeast(0) until area.bottom.toInt().coerceAtMost(a.height)) {
            for (x in area.left.toInt().coerceAtLeast(0) until area.right.toInt().coerceAtMost(a.width)) {
                val p = a.getPixel(x, y)
                val q = b.getPixel(x, y)
                if ((0..16 step 8).any { abs((p shr it and 0xFF) - (q shr it and 0xFF)) > 8 }) n++
            }
        }
        return n
    }

    @Composable
    private fun Player(presentation: NowPlayingPresentation) = NowPlayingScreen(
        uiState = NowPlayingUiState.Playing(
            songTitle = "Lantern",
            artist = "Ezra Collective",
            albumName = "Harbour",
            coverArtUrl = null,
            isPlaying = false,
            durationMs = 240_000L,
            songId = "s0",
            rating = 8f,
            isStarred = true,
            lyrics = List(12) { i -> LyricLine(startMs = i * 18_000L + 3_000L, text = "$Line ${i + 1}") },
            showLyricsTranslation = false,
            lyricsActionInFlight = null,
            lyricsLoading = false,
            queue = emptyList(),
            currentQueueIndex = 0,
            playMode = PlayMode.RepeatAll,
            albumId = "a1",
            artistId = "ar1",
            activityContext = ActivityContext.Album(albumId = "a1", albumName = "Harbour"),
        ),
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
        stageMode = NowPlayingStageMode.Compact,
        detailPage = NowPlayingDetailPage.Lyrics,
        presentation = presentation,
    )

    private companion object {
        const val Line = "Carry me home, line"
    }
}
