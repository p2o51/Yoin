package com.gpo.yoin.ui.nowplaying.compact

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.ui.assertGlides
import com.gpo.yoin.ui.framesOf
import com.gpo.yoin.ui.framesStillAskedForMs
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The collapsed Note window following the playhead through more notes than it has room for. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NoteCompactPaneScrollTest {

    @get:Rule
    val rule = createComposeRule()

    private var playhead by mutableLongStateOf(at(4))

    private fun at(index: Int) = (index + 1) * 10_000L

    private fun setPane() {
        val notes = List(20) { index ->
            SongNote(
                id = "$index",
                trackId = "t",
                content = "note $index",
                createdAt = index.toLong(),
                updatedAt = index.toLong(),
                title = "Harbour Lights",
                artist = "Night QA Band",
                positionMs = at(index),
            )
        }
        rule.setContent {
            YoinTheme {
                Box(modifier = Modifier.height(200.dp)) { NoteCompactPane(notes = notes, positionMs = { playhead }) }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    private fun top(index: Int) = rule.onNodeWithText("note $index").getUnclippedBoundsInRoot().top.value

    /** The row's top from the frame it is first in view, once the playhead is in it. */
    private fun topsOnTheWayTo(index: Int): List<Float> {
        playhead = at(index)
        return rule.framesOf(frames = 70) { runCatching { top(index) }.getOrDefault(Float.NaN) }.dropWhile { it.isNaN() }
    }

    @Test
    fun should_landTheCurrentLineOnceAndForAll_when_theOneAboveItGivesUpItsHeight() {
        setPane()
        val rest = top(4)
        (5..7).forEach { index ->
            val tops = topsOnTheWayTo(index)
            assertGlides(tops, travel = rest - tops.first(), maxStep = 0.3f)
            assertTrue("hops back: $tops", tops.min() >= tops.last() - 0.5f)
        }
        assertEquals("a frame is still asked for", 0L, rule.framesStillAskedForMs())
    }

    @Test
    fun should_landTheCurrentLineInPlace_when_theHighlightGoesBackUp() {
        setPane()
        val rest = top(4)
        (3 downTo 2).forEach { index ->
            val tops = topsOnTheWayTo(index)
            assertGlides(tops, travel = rest - tops.first(), maxStep = 0.3f)
        }
    }

    @Test
    fun should_landTheCurrentLineInPlace_when_itWasOutOfView() {
        setPane()
        val rest = top(4)
        // Just below the window, two windows down and back up.
        listOf(10, 14, 5).forEach { index ->
            val tops = topsOnTheWayTo(index)
            assertEquals("lands: $tops", rest, tops.last(), 0.5f)
            val sign = if (tops.first() > rest) 1f else -1f
            assertTrue("hops back: $tops", tops.all { (it - tops.last()) * sign >= -1f })
            assertTrue("still moving: $tops", tops.takeLast(15).distinct().size == 1)
        }
    }
}
