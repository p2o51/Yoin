package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import com.gpo.yoin.R
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The connecting page gives way to the player, and is back at once for the next start. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class PendingHandOverTest {

    @get:Rule
    val rule = createComposeRule()

    private var state: NowPlayingUiState by mutableStateOf(launching)

    @Test
    fun should_leaveOnlyThePlayer_when_theSongStarts() {
        show()
        pages(1)
        state = playing
        rule.mainClock.advanceTimeBy(32L)
        // Still drawn, but no longer there for a tap or a screen reader.
        pages(0)
        rule.mainClock.advanceTimeBy(1_000L)
        pages(0)
        rule.onAllNodesWithText("Goodnight, Tokyo").assertCountEquals(0)
        rule.onAllNodesWithText("Harbor").onFirst().assertExists()
    }

    @Test
    fun should_showThePageAtOnce_when_anotherSongStartsConnecting() {
        state = playing
        show()
        state = launching
        rule.mainClock.advanceTimeBy(32L)
        pages(1)
        state = playing
        rule.mainClock.advanceTimeBy(64L)
        state = launching
        rule.mainClock.advanceTimeBy(1_000L)
        pages(1)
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
