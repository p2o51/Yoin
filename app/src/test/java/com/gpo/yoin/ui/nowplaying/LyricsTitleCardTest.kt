package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * YOI-48: every song's lyric list opens on its title card, which stays put — same row keys
 * and same place — while the lyrics load, while the intro plays and when the first line lights.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class LyricsTitleCardTest {

    @get:Rule
    val rule = createComposeRule()

    private val title = "You're Under Arrest"
    private val lines = (0 until 12).map { LyricLine(startMs = 4_000L + it * 3_000L, text = "Arrest line $it") }

    // ── Row keys ─────────────────────────────────────────────────────────────

    @Test
    fun should_keepTheTitleCardKey_when_lyricsArrive() {
        val loading = lyricsListRows(hasHeader = true, lineCount = 0, upNextLineCount = null).map { it.key }
        val loaded = lyricsListRows(hasHeader = true, lineCount = 3, upNextLineCount = null).map { it.key }

        assertEquals(listOf<Any>("header", "status", "tail"), loading)
        assertEquals(listOf<Any>("header", 0, 1, 2, "tail"), loaded)
        assertEquals("the card is item 0 on both sides", loading.first(), loaded.first())
    }

    @Test
    fun should_keepEveryKey_when_theNextSongIsStagedBelow() {
        val alone = lyricsListRows(hasHeader = true, lineCount = 3, upNextLineCount = null).map { it.key }
        val staged = lyricsListRows(hasHeader = true, lineCount = 3, upNextLineCount = 2).map { it.key }

        assertEquals(alone.dropLast(1), staged.take(alone.size - 1))
        assertEquals(listOf<Any>("upNextGap", "upNextHeader", "upNext0", "upNext1", "upNextTail"), staged.drop(4))
    }

    @Test
    fun should_haveUniqueKeys_when_everyRowIsPresent() {
        val keys = lyricsListRows(hasHeader = true, lineCount = 40, upNextLineCount = 40).map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }

    // ── Laid out for real ────────────────────────────────────────────────────

    @Test
    fun should_holdTheTitleCardInPlace_when_lyricsLoadAndTheFirstLineLights() {
        var lyrics by mutableStateOf(emptyList<LyricLine>())
        var loading by mutableStateOf(true)
        var position by mutableLongStateOf(0L)
        rule.setContent {
            YoinTheme {
                Box(Modifier.size(360.dp, 640.dp)) {
                    LyricsFullscreenPane(
                        lyrics = lyrics,
                        positionMs = { position },
                        loading = loading,
                        showTranslation = false,
                        autoScrollEnabled = true,
                        recenterRequestKey = 0,
                        onUserScroll = {},
                        onSeekToMs = {},
                        trackKey = "arrest",
                        songTitle = title,
                        artist = "ILLIT",
                        durationMs = 180_000L,
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000L)
        rule.waitForIdle()
        rule.onAllNodesWithText(title).assertCountEquals(1)
        val whileLoading = rule.onNodeWithText(title).getBoundsInRoot().top

        rule.runOnIdle {
            lyrics = lines
            loading = false
        }
        rule.mainClock.advanceTimeBy(2_000L)
        rule.waitForIdle()
        rule.onAllNodesWithText(title).assertCountEquals(1)
        val loaded = rule.onNodeWithText(title).getBoundsInRoot().top
        val firstLine = rule.onNodeWithText("Arrest line 0").getBoundsInRoot().top

        rule.runOnIdle { position = 4_500L }
        rule.mainClock.advanceTimeBy(2_000L)
        rule.waitForIdle()
        rule.onAllNodesWithText(title).assertCountEquals(1)
        val lit = rule.onNodeWithText(title).getBoundsInRoot().top

        assertEquals("card holds through loading", whileLoading.value, loaded.value, 0.5f)
        assertEquals("card holds as the first line lights", loaded.value, lit.value, 0.5f)
        assertTrue("lines sit under the card", firstLine > loaded)
        assertEquals(
            "the first line holds too",
            firstLine.value,
            rule.onNodeWithText("Arrest line 0").getBoundsInRoot().top.value,
            // Lighting up scales the row from its left-middle (0.96 → 1): under a dp.
            1f,
        )
    }
}
