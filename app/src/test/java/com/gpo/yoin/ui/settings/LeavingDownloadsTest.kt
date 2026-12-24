package com.gpo.yoin.ui.settings

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.gpo.yoin.data.offline.OfflineCollection
import com.gpo.yoin.data.offline.OfflineEntry
import io.mockk.every
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A download on its way out keeps its text while its songs go one by one ([LeavingDownloads]). */
@RunWith(RobolectricTestRunner::class)
class LeavingDownloadsTest {

    @get:Rule
    val rule = createComposeRule()

    private val album = mockk<OfflineCollection> { every { key } returns "album" }

    private fun entry(songs: Int) = OfflineEntry(album, total = songs, done = songs, failed = 0, bytes = songs * 10L, order = 0)

    @Test
    fun should_keepTheCount_when_itsSongsGoOneByOne() {
        var live by mutableStateOf(entry(14))
        lateinit var leaving: LeavingDownloads
        rule.mainClock.autoAdvance = false
        rule.setContent {
            leaving = rememberLeavingDownloads()
            Text("${leaving.shown(live).total} songs")
        }
        rule.mainClock.advanceTimeByFrame()

        leaving.keep(listOf(live))
        for (left in 13 downTo 9) {
            live = entry(left)
            repeat(2) { rule.mainClock.advanceTimeByFrame() }
            rule.onAllNodesWithText("14 songs").assertCountEquals(1)
        }
        // Remove all, tapped now, does not take the count as it runs down.
        leaving.keep(listOf(live))
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        rule.onAllNodesWithText("14 songs").assertCountEquals(1)

        // Still there after all this: it says how it stands.
        rule.mainClock.advanceTimeBy(LeavingKeptMs + 100)
        rule.onAllNodesWithText("9 songs").assertCountEquals(1)
    }
}
