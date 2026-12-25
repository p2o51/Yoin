package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The leaving song keeps its lines while it drifts, whatever comes in about the new one meanwhile. */
@RunWith(RobolectricTestRunner::class)
class LyricsTrackTransitionTest {

    @get:Rule
    val rule = createComposeRule()

    private var song by mutableStateOf("a")
    private var words by mutableStateOf("old lines")

    @Test
    fun the_old_lines_leave_on_their_own_time_when_the_new_songs_data_changes() {
        rule.setContent {
            YoinTheme {
                LyricsTrackTransition(trackKey = song, data = words, queueIndex = if (song == "a") 0 else 1, positionMs = { 0L }) { data, _ ->
                    Box(Modifier.fillMaxWidth().height(200.dp)) { Text(data) }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        song = "b"
        words = "loading"
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        words = "new lines"
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.onAllNodesWithText("old lines").assertCountEquals(1)
        // The new song's half of the hand-over: what it shows is up to date.
        repeat(6) { rule.mainClock.advanceTimeByFrame() }
        rule.onAllNodesWithText("new lines").assertCountEquals(1)
        rule.onAllNodesWithText("loading").assertCountEquals(0)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithText("old lines").assertCountEquals(0)
        rule.onAllNodesWithText("new lines").assertCountEquals(1)
    }

    @Test
    fun turned_back_at_once_it_shows_the_first_song_again() {
        rule.setContent {
            YoinTheme {
                LyricsTrackTransition(trackKey = song, data = words, queueIndex = if (song == "a") 0 else 1, positionMs = { 0L }) { data, _ ->
                    Text(data)
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        song = "b"
        words = "new lines"
        repeat(4) { rule.mainClock.advanceTimeByFrame() }
        song = "a"
        words = "old lines"
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithText("old lines").assertCountEquals(1)
        rule.onAllNodesWithText("new lines").assertCountEquals(0)
    }
}
