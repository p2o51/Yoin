package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import com.gpo.yoin.R
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.common.UiText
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

/** The connecting page gives way to the player, and is back at once for the next start. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PendingHandOverTest {

    @get:Rule
    val rule = createComposeRule()

    private var state: NowPlayingUiState by mutableStateOf(launching)

    private val handOver = PendingHandOver()

    @Test
    fun should_takeThePageOutBeforeThePlayer_when_theSongStarts() {
        drive()
        assertTurn(page = 1f, player = 0f)
        state = playing
        val turns = frames(30)
        assertTrue("the page fades: $turns", turns.count { (page, _) -> page > 0f && page < 1f } >= 3)
        assertTrue("then the player does: $turns", turns.count { (_, player) -> player > 0f && player < 1f } >= 3)
        assertTrue("never both: $turns", turns.none { (page, player) -> page > 0f && player > 0f })
        assertTurn(page = 0f, player = 1f)
    }

    @Test
    fun should_endOnThePlayer_when_aStartIsInterruptedPartWay() {
        drive()
        // Once with the page still going, once with the player already coming.
        for (partWay in listOf({ handOver.pageAlpha }, { handOver.playerAlpha })) {
            state = playing
            val reached = (1..30).any {
                frames(1)
                partWay() > 0f && partWay() < 1f
            }
            assertTrue("interrupted part-way", reached)
            state = launching
            frames(2)
            assertTurn(page = 1f, player = 0f)
        }
        state = playing
        frames(30)
        assertTurn(page = 0f, player = 1f)
    }

    @Test
    fun should_cutStraightToThePlayer_when_itIsStillRising() {
        drive(atOnce = true)
        state = playing
        frames(2)
        assertTurn(page = 0f, player = 1f)
    }

    @Test
    fun should_drawThePageStillAndThenThePlayer_when_theSongStarts() {
        show()
        pages(1)
        val connecting = shot()
        state = playing
        frames(2)
        // Still drawn, but no longer there for a tap or a screen reader.
        pages(0)
        val leaving = shot()
        frames(60)
        pages(0)
        rule.onAllNodesWithText("Goodnight, Tokyo").assertCountEquals(0)
        val title = rule.onAllNodesWithText("Harbor").onFirst().fetchSemanticsNode().boundsInRoot
        val player = shot()
        val gone = difference(connecting, leaving)
        val toCome = difference(leaving, player)
        assertTrue("the page is still drawn: $gone from it, $toCome from the player", gone < toCome)
        val before = contrast(connecting, title)
        val after = contrast(player, title)
        assertTrue("the player's title is drawn: $after, $before before", after > 0.5f)
    }

    @Test
    fun should_showThePageAtOnce_when_anotherSongStartsConnecting() {
        state = playing
        show()
        state = launching
        frames(2)
        pages(1)
        state = playing
        frames(4)
        state = launching
        frames(60)
        pages(1)
    }

    private fun drive(atOnce: Boolean = false) {
        rule.mainClock.autoAdvance = false
        rule.setContent { handOver.Drive(state, atOnce) }
        frames(2)
    }

    /** The page's and the player's alpha on each of the next [count] frames. */
    private fun frames(count: Int): List<Pair<Float, Float>> = List(count) {
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
        handOver.pageAlpha to handOver.playerAlpha
    }

    private fun assertTurn(page: Float, player: Float) {
        assertEquals("page", page, handOver.pageAlpha, 0f)
        assertEquals("player", player, handOver.playerAlpha, 0f)
    }

    private fun shot(): PixelMap = rule.onRoot().captureToImage().toPixelMap()

    private fun difference(a: PixelMap, b: PixelMap): Float {
        var sum = 0f
        for (y in 0 until a.height step 2) for (x in 0 until a.width step 2) sum += abs(a[x, y].luminance() - b[x, y].luminance())
        return sum / (a.width * a.height / 4)
    }

    private fun contrast(map: PixelMap, area: Rect): Float {
        val light = (area.top.toInt() until area.bottom.toInt()).flatMap { y ->
            (area.left.toInt() until area.right.toInt()).map { x -> map[x, y].luminance() }
        }
        return light.max() - light.min()
    }

    private fun pages(count: Int) = rule.onAllNodesWithTag(PendingBackTag).assertCountEquals(count)

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                Box(Modifier.fillMaxSize()) {
                    NowPlayingScreen(
                        uiState = state,
                        positionMs = { 0L },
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
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(500L)
    }

    private companion object {
        val launching = NowPlayingUiState.Launching(
            songTitle = "Goodnight, Tokyo",
            artist = "The Meridians",
            albumName = "Glass Orchard",
            coverArtUrl = null,
            durationMs = 240_000L,
            hint = UiText.Res(R.string.np_msg_connecting_spotify),
        )
        val playing = NowPlayingUiState.Playing(
            songTitle = "Harbor",
            artist = "The Meridians",
            albumName = "Glass Orchard",
            coverArtUrl = null,
            isPlaying = true,
            durationMs = 240_000L,
            songId = "subsonic:1",
            rating = 0f,
            isStarred = false,
            lyrics = emptyList(),
            showLyricsTranslation = false,
            lyricsActionInFlight = null,
            lyricsLoading = false,
            queue = emptyList(),
            currentQueueIndex = 0,
            playMode = PlayMode.RepeatAll,
            albumId = "a1",
            artistId = "ar1",
            activityContext = ActivityContext.None,
        )
    }
}
