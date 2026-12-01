package com.gpo.yoin.widget

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.glance.LocalState
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.ConnectionPhase
import com.gpo.yoin.player.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A Glance session that is still running when the widget is told to redraw keeps the data its provideGlance read:
 * Continue playing kept showing PAUSE after a pause (tablet test, 2026-11-30). [reload] moves the data version in
 * the widget's state; [rememberWidgetData] must read the data again then — and only then.
 */
@RunWith(RobolectricTestRunner::class)
class WidgetReloadTest {

    @get:Rule
    val rule = createComposeRule()

    private val track = Track(
        id = MediaId(MediaId.PROVIDER_SUBSONIC, "t1"),
        title = "Andromeda",
        artist = "Weyes Blood",
        artistId = null,
        album = "Titanic Rising",
        albumId = null,
        coverArt = null,
        durationSec = 240,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )

    private fun ui(playing: Boolean): ContinuePlayingUi {
        val state = PlaybackState(currentTrack = track, isPlaying = playing, playWhenReady = playing, connectionPhase = ConnectionPhase.Ready)
        return ContinuePlayingData.build({ it }, WidgetLiveTrack.of(state, ActivityContext.None), null, emptyList()) { null }!!
    }

    @Test
    fun should_showPlay_when_pausedWhileTheSessionStillRuns() {
        var state: Preferences by mutableStateOf(preferencesOf(WidgetDataVersionKey to 3L))
        var playerPlaying = true
        var loads = 0
        var shown: ContinuePlayingUi? = null
        rule.setContent {
            CompositionLocalProvider(LocalState provides state) {
                shown = rememberWidgetData(ui(playing = true), startVersion = 3L) {
                    loads++
                    ui(playerPlaying)
                }
            }
        }
        rule.waitForIdle()
        assertEquals(0, loads)
        assertEquals(ContinuePlayingMode.Playing, shown?.mode)

        // The pause: the player stops, then the refresh moves the version (reload) and recomposes the session.
        playerPlaying = false
        state = preferencesOf(WidgetDataVersionKey to 4L)
        rule.waitForIdle()
        assertEquals(1, loads)
        assertEquals(ContinuePlayingMode.Paused, shown?.mode)
        assertEquals(false, shown?.playing)
    }

    @Test
    fun should_keepWhatIsShown_when_aReloadCannotRead() {
        var state: Preferences by mutableStateOf(preferencesOf())
        var shown: String? = null
        rule.setContent {
            CompositionLocalProvider(LocalState provides state) {
                shown = rememberWidgetData("memory", startVersion = 0L) { null }
            }
        }
        state = preferencesOf(WidgetDataVersionKey to 1L)
        rule.waitForIdle()
        assertEquals("memory", shown)
    }
}
