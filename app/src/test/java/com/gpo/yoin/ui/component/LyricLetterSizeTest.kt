package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.nowplaying.LyricLine
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The small lyrics window: as the current line moves on, the letters grow and shrink; they never change size at once. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp-notnight")
class LyricLetterSizeTest {
    @get:Rule
    val rule = createComposeRule()

    private var positionMs by mutableLongStateOf(5_100L)

    @Test
    fun should_growAndShrinkTheLettersWithoutAJump_whenTheLineMovesOn() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                LyricsDisplay(
                    lyrics = LINES.mapIndexed { i, text -> LyricLine(startMs = i * 5_000L, text = text) },
                    positionMs = { positionMs },
                    modifier = Modifier.width(320.dp).height(180.dp),
                )
            }
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        assertEquals("the current line at rest", 16f, letters(LINES[1]), 0.05f)
        assertEquals("the next line at rest", 14f * 0.94f, letters(LINES[2]), 0.05f)

        positionMs = 10_100L
        val leaving = mutableListOf(16f)
        val arriving = mutableListOf(14f * 0.94f)
        repeat(60) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            leaving += letters(LINES[1])
            arriving += letters(LINES[2])
        }

        listOf(leaving, arriving).forEach { sizes ->
            val step = sizes.zipWithNext { a, b -> abs(b - a) }.max()
            assertTrue("largest step $step in $sizes", step < 0.7f)
        }
        assertEquals("the line just sung, at rest", 14f * 0.94f, leaving.last(), 0.05f)
        assertEquals("the new current line, at rest", 16f, arriving.last(), 0.05f)
    }

    /** Weight, line height and place go with the size: no step of any of them is more than a small part of the whole. */
    @Test
    fun should_takeTheNewStyleInSmallSteps_whenTheLineMovesOn() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                LyricsDisplay(
                    lyrics = LINES.mapIndexed { i, text -> LyricLine(startMs = i * 5_000L, text = text) },
                    positionMs = { positionMs },
                    modifier = Modifier.width(320.dp).height(180.dp),
                )
            }
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        val gap = { middle(LINES[2]) - middle(LINES[1]) }
        positionMs = 10_100L
        val weights = mutableListOf(style(LINES[2]).fontWeight!!.weight)
        val gaps = mutableListOf(gap())
        repeat(60) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            weights += style(LINES[2]).fontWeight!!.weight
            gaps += gap()
        }
        assertEquals("one cut at a time", listOf(400, 450, 500, 550, 600), weights.distinct())
        val jump = gaps.zipWithNext { a, b -> abs(b - a) }.max()
        assertTrue("the lines do not jump: $jump in $gaps", jump < 1.6f)
    }

    private fun style(text: String): TextStyle {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(text).fetchSemanticsNode().config
            .getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!.invoke(results)
        return results.single().layoutInput.style
    }

    private fun middle(text: String): Float {
        val coordinates = rule.onNodeWithText(text).fetchSemanticsNode().layoutInfo.coordinates
        val root = generateSequence(coordinates) { it.parentLayoutCoordinates }.last()
        return root.localBoundingBoxOf(coordinates, clipBounds = false).center.y
    }

    /** The letters' size on screen, in sp: the style laid out times the scale it is drawn at. */
    private fun letters(text: String): Float {
        val node = rule.onNodeWithText(text).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!.invoke(results)
        val coordinates = node.layoutInfo.coordinates
        val root = generateSequence(coordinates) { it.parentLayoutCoordinates }.last()
        val drawn: Rect = root.localBoundingBoxOf(coordinates, clipBounds = false)
        return results.single().layoutInput.style.fontSize.value * drawn.width / coordinates.size.width
    }

    private companion object {
        val LINES = listOf("First line", "Second line", "Third line", "Fourth line", "Fifth line", "Sixth line")
    }
}
