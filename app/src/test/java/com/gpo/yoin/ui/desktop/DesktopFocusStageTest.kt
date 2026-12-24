package com.gpo.yoin.ui.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.component.NoteDraftState
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.LyricLine
import com.gpo.yoin.ui.nowplaying.NowPlayingUiState
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Full-window Focus with and without lyrics: today's two layouts at rest, one spring between them. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp-mdpi")
class DesktopFocusStageTest {

    @get:Rule
    val rule = createComposeRule()

    private var shown by mutableStateOf(pages())

    @Test
    fun should_restWhereItDid_when_lyricsComeAndGo() {
        rule.mainClock.autoAdvance = false
        rule.setContent { YoinTheme { DesktopFocus(pages = shown, onExit = {}) } }
        rule.mainClock.advanceTimeBy(500L)
        assertBeside()

        shown = pages(sung = false)
        rule.waitForIdle()
        val lefts = List(90) {
            rule.mainClock.advanceTimeByFrame()
            artist().left.value
        }
        assertAlone()
        assertTrue("it glides: $lefts", lefts.zipWithNext { a, b -> abs(b - a) }.max() < 0.2f * (lefts.last() - lefts.first()))
        assertEquals("no lyrics left behind", 0, rule.onAllNodesWithText(Line).fetchSemanticsNodes().size)

        shown = pages()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_500L)
        assertBeside()
        assertEquals(1, rule.onAllNodesWithText(Line).fetchSemanticsNodes().size)
    }

    private fun artist() = rule.onNodeWithText("林间").getUnclippedBoundsInRoot()

    private val room = DesktopShellMetrics.BarHeight.value + DesktopShellMetrics.Gap.value * 3

    private fun assertBeside() = assertBlock(side = minOf(1280f * 0.36f, 800f - room - 180f), middle = false)

    private fun assertAlone() = assertBlock(side = minOf(1280f * 0.5f, 800f - room - 160f), middle = true)

    /** The words start with the cover, 20dp under it, and the two are in the middle of the height they have. */
    private fun assertBlock(side: Float, middle: Boolean) {
        val artist = artist()
        val words = rule.onNodeWithText("灯塔").getUnclippedBoundsInRoot().bottom.value - artist.top.value
        assertEquals("left", if (middle) 56f + (1280f - 96f - side) / 2f else 56f, artist.left.value, 1f)
        val height = 800f - 72f - room
        assertEquals("top", 72f + (height - side - 20f - words) / 2f + side + 20f, artist.top.value, 1f)
    }

    private fun pages(sung: Boolean = true): DesktopNowPlayingPages {
        val state = NowPlayingUiState.Playing(
            songTitle = "灯塔",
            artist = "林间",
            albumName = "夜航",
            coverArtUrl = null,
            isPlaying = true,
            durationMs = 247_000L,
            songId = "subsonic:s1",
            rating = 9.2f,
            isStarred = true,
            lyrics = listOf(
                "雾从海面升起来", "灯塔数着每一艘船", "你说远方只是另一种近", "我把名字留在潮水里",
                "夜航的人不说再见", "只把灯光留给岸边", "风翻过旧船票的背面", "那一行字还没有褪色",
                "北方的信还在路上", "我们在回声里等待", "灯亮了，又暗了",
            ).takeIf { sung }.orEmpty().mapIndexed { i, text -> LyricLine(startMs = 6_000L * i, text = text) },
            showLyricsTranslation = false,
            lyricsActionInFlight = null,
            lyricsLoading = false,
            queue = emptyList(),
            currentQueueIndex = 0,
            playMode = PlayMode.RepeatAll,
            albumId = "subsonic:a1",
            artistId = null,
            activityContext = ActivityContext.None,
        )
        return DesktopNowPlayingPages(
            state = state,
            positionMs = { 20_000L },
            aboutUiState = AboutUiState.Idle,
            notes = listOf(
                note("n1", 12_000L, "雾声进来的那一下，像有人推开了窗"),
                note("n2", 58_000L, "Chorus lands on the second pass"),
            ),
            noteDraft = NoteDraftState(),
            onSeekToMs = {},
            onAboutOpened = {},
            onRetryAbout = {},
            onSaveNote = {},
            onDeleteNote = {},
        )
    }

    private fun note(id: String, at: Long, text: String) = SongNote(
        id = id,
        trackId = "s1",
        content = text,
        createdAt = NOW,
        updatedAt = NOW,
        title = "灯塔",
        artist = "林间",
        positionMs = at,
    )

    private companion object {
        const val Line = "雾从海面升起来"
        const val NOW = 1_760_000_000_000L
    }
}
