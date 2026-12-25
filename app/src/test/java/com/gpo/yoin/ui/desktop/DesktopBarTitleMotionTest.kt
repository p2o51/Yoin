package com.gpo.yoin.ui.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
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

/** A song change on the desktop bar: the artist changes as the title does, and what stands before them glides. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w1280dp-h100dp-mdpi")
class DesktopBarTitleMotionTest {

    @get:Rule
    val rule = createComposeRule()

    private var playing by mutableStateOf(song("Bell", "Ada"))

    private fun song(title: String, artist: String) = DesktopNowPlaying(
        songId = title,
        title = title,
        artist = artist,
        coverUrl = null,
        rating = null,
        isStarred = false,
        canLike = true,
        isPlaying = false,
        durationMs = 200_000L,
    )

    private fun show(motion: MotionProfile = MotionProfile.Full) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides motion) {
                YoinTheme {
                    Box(Modifier.fillMaxWidth().height(80.dp)) {
                        DesktopPlayerBar(
                            playing = playing,
                            positionMs = { 0L },
                            bufferedMs = { 0L },
                            tools = DesktopBarTools(),
                            actions = DesktopBarActions(),
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(500)
    }

    private fun frame() {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun titleLeft(): Float = rule.onNodeWithTag(DesktopBarTags.TITLE).getUnclippedBoundsInRoot().left.value

    private fun shown(text: String): Int =
        rule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun should_glideTheTitlesEdge_when_theNextArtistIsLonger() {
        show()
        val lefts = mutableListOf(titleLeft())
        playing = song("Cove", "The Meridians Orchestra")
        repeat(60) {
            frame()
            lefts += titleLeft()
        }
        val travel = abs(lefts.last() - lefts.first())
        assertTrue("the longer artist takes more room ($travel dp)", travel > 60f)
        val biggest = lefts.zipWithNext { a, b -> abs(b - a) }.max()
        assertTrue("one frame moved $biggest of $travel dp ($lefts)", biggest < travel * 0.35f)
    }

    @Test
    fun should_softenTheCutLetters_when_theLineIsNarrowerThanTheLongerArtist() {
        show()
        fun line() = rule.onNodeWithTag(DesktopBarTags.TITLE).getUnclippedBoundsInRoot()
        val start = line().run { right - left }
        playing = song("Cove", "The Meridians Orchestra")
        val cuts = mutableListOf<Pair<Float, Float>>()
        repeat(40) {
            frame()
            val bounds = line()
            val image = rule.onRoot().captureToImage().toPixelMap()
            // The artist's half of the line: how far each column stands off the bar, in the words and at their edge.
            val rows = ((bounds.top + bounds.bottom).value / 2 + 2).toInt() until bounds.bottom.value.toInt()
            val left = bounds.left.value.toInt() + 12
            val bar = image[left - 3, rows.first]
            fun off(x: Int) = rows.maxOf { abs(image[x, it].luminance() - bar.luminance()) }
            cuts += (bounds.right - bounds.left - start).value to
                off(left) / (left + 20 until left + 60).maxOf(::off).coerceAtLeast(0.01f)
        }
        val full = cuts.last().first
        val moving = cuts.filter { it.first > 2f && it.first < full }
        assertTrue("some frames cut the words ($cuts)", moving.size > 4)
        assertTrue("a hard edge through the letters ($cuts)", moving.all { it.second < 0.5f })
    }

    @Test
    fun should_keepTheWidthUntilTheOldWordsAreGone_when_motionIsReduced() {
        playing = song("Bell", "The Meridians Orchestra")
        show(MotionProfile.AdaptiveReduced)
        fun line() = rule.onNodeWithTag(DesktopBarTags.TITLE).getUnclippedBoundsInRoot()
        val edge = line().right.value.toInt()
        val old = line().run { right - left }.value
        playing = song("Cove", "Ada")
        // The line's width, and how far the artist's words stand off the bar where the short name goes.
        val frames = (0 until 30).map {
            frame()
            val bounds = line()
            val image = rule.onRoot().captureToImage().toPixelMap()
            val rows = ((bounds.top + bounds.bottom).value / 2 + 2).toInt() until bounds.bottom.value.toInt()
            val end = edge - 12
            val bar = image[edge - 4, rows.first].luminance()
            (bounds.right - bounds.left).value to
                (end - 20 until end).maxOf { x -> rows.maxOf { abs(image[x, it].luminance() - bar) } }
        }
        val new = frames.last().first
        val step = frames.indexOfFirst { it.first < old - 1f }
        assertTrue("the shorter artist takes less room ($frames)", new < old - 60f)
        assertTrue("the old words fade in their own width ($frames)", step > 2)
        assertTrue("old words cut to the new width ($frames)", frames[step].second < 0.05f)
        assertTrue("one step ($frames)", frames.drop(step).all { it.first == new })
        assertTrue("the new words come ($frames)", frames.last().second > 0.2f)
    }

    @Test
    fun should_fadeOnlyWhatIsCut() {
        // At rest on either text, and past the wide one: nothing.
        assertEquals(0f, barTitleCutFade(40f, 40, 140, 16f))
        assertEquals(0f, barTitleCutFade(140f, 40, 140, 16f))
        assertEquals(0f, barTitleCutFade(142f, 40, 140, 16f))
        assertEquals(0f, barTitleCutFade(40f, 0, 0, 16f))
        // Never into the narrow text, and thinner as the last letter comes out.
        assertEquals(5f, barTitleCutFade(45f, 40, 140, 16f))
        assertEquals(16f, barTitleCutFade(90f, 40, 140, 16f))
        assertEquals(15f, barTitleCutFade(137f, 40, 140, 16f))
        assertEquals(5f, barTitleCutFade(139f, 40, 140, 16f))
        // Interrupted, narrower than both.
        assertEquals(16f, barTitleCutFade(20f, 40, 140, 16f))
    }

    @Test
    fun should_changeTheArtistWithTheTitle_when_theSongChanges() {
        show()
        playing = song("Cove", "Meridians")
        repeat(3) { frame() }
        // Both lines are on their way: the old words are still there.
        assertEquals(1, shown("Bell"))
        assertEquals(1, shown("Ada"))
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals(0, shown("Bell"))
        assertEquals(0, shown("Ada"))
        assertEquals(1, shown("Meridians"))
    }

    @Test
    fun should_leaveTheArtistAlone_when_theNextSongIsTheirsToo() {
        show()
        playing = song("Cove", "Ada")
        repeat(20) {
            frame()
            assertEquals(1, shown("Ada"))
        }
    }
}
