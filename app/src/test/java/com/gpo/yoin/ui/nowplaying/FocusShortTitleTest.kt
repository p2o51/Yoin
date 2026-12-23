package com.gpo.yoin.ui.nowplaying

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * Focus on a phone on its side: the title stays under the size of the line being sung, and the artist's name
 * (YOI-161) is whole: every row of it, and all of the name wherever one or two lines of the column hold it.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusShortTitleTest(private val width: Int, private val height: Int, private val fontScale: Float) {

    companion object {
        @JvmStatic
        @Parameters(name = "{0} x {1}, type x {2}")
        fun windows() = listOf(914 to 411, 780 to 360, 640 to 360).flatMap { (w, h) -> listOf(1f, 1.3f).map { arrayOf<Any>(w, h, it) } }
    }

    @get:Rule
    val rule = createComposeRule()

    init {
        RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp-land-xhdpi")
        RuntimeEnvironment.setFontScale(fontScale)
    }

    private val host = FocusInkHost()
    private val title = "Goodnight, Tokyo"
    private var artist by mutableStateOf("The Meridians")
    private var timed by mutableStateOf(true)
    private var opened by mutableIntStateOf(0)

    @Test
    fun should_setTheTitleUnderTheSungLine_andTheArtistWhole() {
        lateinit var view: View
        rule.mainClock.autoAdvance = false
        rule.setContent {
            view = LocalView.current
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(Modifier.fillMaxSize()) {
                        CompositionLocalProvider(LocalFocusInkHost provides host, LocalOpeningFormatTags provides OpeningFormatTags()) {
                            key(opened) { Player() }
                        }
                    }
                }
            }
        }
        val density = 2f
        for (name in listOf("The Meridians", "gypsy jogging", "宇多田ヒカル feat. Skrillex & Poo Bear", "Mina Asahi, Ren Kudo & The Glass Orchard Symphony", LongName)) {
            for (withLyrics in listOf(true, false)) for ((left, right) in listOf(48 to 0, 0 to 48)) {
                rule.runOnIdle {
                    artist = name
                    timed = withLyrics
                    opened++
                }
                rule.mainClock.advanceTimeByFrame()
                for (shown in listOf(true, false)) {
                    if (!shown) ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
                    // (the window hands out its own insets again on the way)
                    repeat(10) {
                        rule.runOnIdle {
                            val cutout = Insets.of((left * density).toInt(), 0, (right * density).toInt(), 0)
                            ViewCompat.dispatchApplyWindowInsets(
                                view.rootView,
                                WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.displayCutout(), cutout).build(),
                            )
                        }
                        rule.mainClock.advanceTimeBy(500L)
                    }
                    val what = "$width x $height, type x $fontScale, '$name', lyrics $withLyrics, cutout $left/$right, controls $shown"
                    rule.runOnIdle { assertEquals(what, if (shown) 1f else 0f, host.controlsShown, 0f) }
                    if (left > 0) assertTrue("$what: clear of the cutout", host.titleLeft >= left * density)
                    checkArtist(what, name, density)
                    checkTitle(what, withLyrics, shown, name, density)
                }
            }
        }
    }

    private fun checkArtist(what: String, name: String, density: Float) {
        val node = only(what, name, ArtistSp)
        val text = node.text()
        // (one that scrolls runs on past its row, which cuts it there)
        val room = if (name == LongName) node.boundsInRoot else boundsOf(node)
        assertTrue("$what: ${text.multiParagraph.height / density} dp of type in ${node.size.height / density}", node.size.height >= text.multiParagraph.height - 1f)
        assertTrue("$what: at $room", room.top >= 0f && room.bottom <= height * density && room.left >= 0f && room.right <= width * density)
        val whole = node.size.width >= text.multiParagraph.intrinsics.maxIntrinsicWidth - 1f || text.lineCount == 2
        if (name == LongName) {
            assertEquals("$what: too long for two lines, it scrolls on one", 1, text.lineCount)
        } else {
            assertTrue("$what: ${text.lineCount} line(s), ${node.size.width / density} dp for ${text.multiParagraph.intrinsics.maxIntrinsicWidth / density}", whole)
            assertTrue("$what: no letter is left out", !text.isLineEllipsized(text.lineCount - 1))
        }
    }

    private fun checkTitle(what: String, withLyrics: Boolean, controls: Boolean, name: String, density: Float) {
        val node = only(what, title, TitleSp)
        val usual = with(node.layoutInfo.density) { node.text().layoutInput.style.fontSize.toDp().value }
        val drawn = boundsOf(node).height / node.size.height * usual
        if (withLyrics) {
            assertTrue("$what: the title at $drawn, the sung line at ${host.lyricTypeDp}", drawn <= host.lyricTypeDp && drawn >= host.lyricTypeDp * 0.9f)
        } else {
            assertEquals("$what: nothing sung beside it", usual, drawn, 0.1f)
        }
        val at = boundsOf(node)
        val artist = only(what, name, ArtistSp).boundsInRoot
        assertTrue("$what: title $at, artist $artist", if (withLyrics) at.bottom <= artist.top + 1f else artist.bottom <= at.top + 1f)
        assertTrue("$what: title $at in the window", at.top >= 0f && at.bottom <= height * density)
        val keys = checkNotNull(host.controlsRect)
        if (controls) {
            val block = Rect(minOf(at.left, artist.left), minOf(at.top, artist.top), maxOf(at.right, artist.right), maxOf(at.bottom, artist.bottom))
            assertTrue("$what: controls $keys over the title $block", !keys.overlaps(block))
            assertTrue("$what: controls $keys in the window", keys.top >= 0f && keys.bottom <= height * density)
        }
    }

    /** The title's block has it at [sp]; the hidden page beside it may say it too, in its own size. */
    private fun only(what: String, text: String, sp: Float): SemanticsNode {
        val nodes = rule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes()
            .filter { it.text().layoutInput.style.fontSize.value == sp }
        assertEquals("$what: '$text' is set once", 1, nodes.size)
        return nodes.single()
    }

    /** Where it stands in the window, not clipped to it. */
    private fun boundsOf(node: SemanticsNode): Rect {
        val c = node.layoutInfo.coordinates
        val a = c.localToRoot(androidx.compose.ui.geometry.Offset.Zero)
        val b = c.localToRoot(androidx.compose.ui.geometry.Offset(c.size.toSize().width, c.size.toSize().height))
        return Rect(a, b)
    }

    private fun SemanticsNode.text(): TextLayoutResult {
        val result = mutableListOf<TextLayoutResult>()
        config[SemanticsActions.GetTextLayoutResult].action!!.invoke(result)
        return result.single()
    }

    @androidx.compose.runtime.Composable
    private fun Player() = NowPlayingScreen(
        uiState = playing(),
        positionMs = { 17_500L },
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
        presentation = NowPlayingPresentation.Landscape,
    )

    private fun playing() = NowPlayingUiState.Playing(
        songTitle = title,
        artist = artist,
        albumName = "Glass Orchard",
        coverArtUrl = null,
        isPlaying = true,
        durationMs = 240_000L,
        songId = "$artist $timed $opened",
        rating = 8.4f,
        isStarred = true,
        lyrics = if (timed) List(12) { LyricLine(startMs = it * 5_000L, text = "We let the lanterns go $it") } else emptyList(),
        showLyricsTranslation = false,
        lyricsActionInFlight = null,
        lyricsLoading = false,
        queue = listOf(QueueItem("1", title, artist, null)),
        currentQueueIndex = 0,
        playMode = PlayMode.RepeatAll,
        albumId = "a1",
        artistId = "ar1",
        // the format's tags share the artist's row as the player opens: Focus leaves them out
        formatTags = listOf("FLAC", "24-bit/96 kHz"),
        activityContext = ActivityContext.None,
    )
}

private const val TitleSp = 22f
private const val ArtistSp = 14f
private const val LongName = "Mina Asahi, Ren Kudo, The Glass Orchard Symphony, Ida Holm, Noor Vance, The Paper Lantern Choir & The Harbour Lights Ensemble"
