package com.gpo.yoin.ui.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.gpo.yoin.shared.home.homeGridContentDp
import com.gpo.yoin.ui.theme.YoinDarkColorScheme
import com.gpo.yoin.ui.theme.YoinLightColorScheme
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「歌词一句」 on the two-column grid: the wide card's fit and wash, paging, and its unit count kept apart from its card count. */
class HomeLyricUnitsTest {

    private val wide = HomeLayout.WideDefault

    @Test
    fun should_fitTheWideLyricInItsUnits_atItsSmallestSize() {
        // The tallest the card's other lines get: the eyebrow (labelMedium) and its gap, the song (title over
        // artist at 2 units, one line at 1) and its gap. The lyric's most lines must fit what's left at its
        // smallest size, so a long lyric steps down instead of clipping.
        listOf(1, 2).forEach { units ->
            val spec = lyricBackdropSpec(units)
            val eyebrow = 16f + if (spec.songOnOneLine) 6f else 12f
            val song = if (spec.songOnOneLine) 20f + 6f else 20f + 16f + 14f
            val box = homeGridContentDp(units) - 2 * spec.paddingDp - eyebrow - song
            val lines = spec.maxLines * spec.minSp * LyricBackdropTokens.LineHeightEm
            assertTrue("$units units: $lines in $box", lines <= box)
        }
        // About 28sp on the default two units (owner's option A); the 1-unit row keeps a smaller face.
        assertEquals(28f, lyricBackdropSpec(2).maxSp)
        assertTrue(lyricBackdropSpec(1).maxSp < lyricBackdropSpec(2).maxSp)
        // Two lines of the largest size still fit a 1-unit card with its eyebrow.
        val one = lyricBackdropSpec(1)
        val oneBox = homeGridContentDp(1) - 2 * one.paddingDp - (16f + 6f) - (20f + 6f)
        assertTrue(2 * one.maxSp * LyricBackdropTokens.LineHeightEm <= oneBox)
    }

    @Test
    fun should_washTheCoverSolid_toItsEdge_andMostlyTint_underTheWords() {
        // A foldable's full-row card (382 × 314dp) and a tablet's (602 × 314dp), at 1px = 1dp.
        listOf(382f, 602f).forEach { width ->
            val coverStart = width - 314f
            val textEnd = lyricBackdropTextEnd(width, paddingPx = 24f, textMaxPx = LyricBackdropTokens.TextMaxWidth.value)
            val stops = lyricBackdropScrim(width, coverStart, textEnd)
            assertEquals(0f to 1f, stops.first())
            assertEquals(1f to LyricBackdropTokens.EndScrim, stops.last())
            // Start to end, the fractions rise and the opacity only falls.
            stops.zipWithNext().forEach { (a, b) ->
                assertTrue("$stops", a.first <= b.first && a.second >= b.second)
            }
            // Solid where the cover starts (no seam), at least the text scrim as far as the words reach.
            assertEquals(1f, alphaAt(stops, coverStart / width), 1e-4f)
            assertTrue(alphaAt(stops, textEnd / width) >= LyricBackdropTokens.TextScrim - 1e-4f)
        }
        // A cover that starts past the words: solid to its edge, then thinning.
        assertEquals(listOf(0f to 1f, .8f to 1f, 1f to LyricBackdropTokens.EndScrim), lyricBackdropScrim(1000f, 800f, 500f))
    }

    @Test
    fun should_keepTheWordsReadable_overAWhiteOrABlackCover() {
        // Every tone a cover's tint can take (toneBackdropBase clamps saturation to 0.18–0.78, lightness to
        // 0.24–0.62), in both themes, washed at the text scrim over the worst covers there are.
        listOf(YoinLightColorScheme, YoinDarkColorScheme).forEach { scheme ->
            for (hue in 0 until 360 step 30) {
                for (saturation in listOf(.18f, .78f)) {
                    for (lightness in listOf(.24f, .62f)) {
                        val tint = activityCardTint(scheme.surfaceContainerLow, Color.hsl(hue.toFloat(), saturation, lightness))
                        listOf(Color.White, Color.Black).forEach { cover ->
                            val under = tint.copy(alpha = LyricBackdropTokens.TextScrim).compositeOver(cover)
                            val what = "hue $hue s $saturation l $lightness on $cover"
                            // The lyric (large text needs 3:1) holds body-text contrast.
                            assertTrue("lyric $what", contrast(scheme.onSurface, under) >= 4.5)
                            // The artist line, in the muted ink, holds large-text contrast even there.
                            assertTrue("artist $what", contrast(scheme.onSurfaceVariant, under) >= 3.0)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun should_holdShortCjkPhrasesTogether_andLeaveTheRestBreakable() {
        val j = '\u2060'
        // Two short phrases: each held, the space between them the break.
        assertEquals("下${j}雨${j}的${j}时${j}候 我${j}们${j}都${j}不${j}说${j}话", lyricPhraseText("下雨的时候 我们都不说话"))
        // A run longer than a line holds stays breakable; Latin words and the lyric's own lines are untouched.
        assertEquals("只是把伞往你那边多偏一点", lyricPhraseText("只是把伞往你那边多偏一点"))
        assertEquals("Hold the night,\nthe morning", lyricPhraseText("Hold the night,\nthe morning"))
        // Punctuation is a break place of its own; kana and Hangul are held too.
        assertEquals("你${j}好，世${j}界\nさ${j}よ${j}な${j}ら 사${j}랑", lyricPhraseText("你好，世界\nさよなら 사랑"))
    }

    private fun alphaAt(stops: List<Pair<Float, Float>>, at: Float): Float {
        val (a, b) = stops.zipWithNext().first { (a, b) -> at >= a.first && at <= b.first }
        if (b.first == a.first) return b.second
        return a.second + (b.second - a.second) * (at - a.first) / (b.first - a.first)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    @Test
    fun should_pageOneCardInAHalf_twoInAFullRow() {
        assertEquals(1, lyricUnitPerPage(half = true))
        assertEquals(2, lyricUnitPerPage(half = false))
        assertEquals(4, lyricUnitPages(cards = 4, perPage = 1))
        assertEquals(2, lyricUnitPages(cards = 4, perPage = 2))
        assertEquals(2, lyricUnitPages(cards = 3, perPage = 2))
        assertEquals(0, lyricUnitPages(cards = 0, perPage = 2))
    }

    @Test
    fun should_keepUnitsApartFromTheCardCount() {
        // Two cards (S) on the phone doesn't make the grid's row 1 unit.
        val twoCards = wide.withRows(HomeSection.LyricHighlight, HomeRowPreset.S)
        assertEquals(2, twoCards.unitsOf(HomeSection.LyricHighlight))
        // Setting units leaves the card count alone, and is read back.
        val oneUnit = twoCards.withUnits(HomeSection.LyricHighlight, 1)
        assertEquals(1, oneUnit.unitsOf(HomeSection.LyricHighlight))
        assertEquals(HomeRowPreset.S, oneUnit.rowsOf(HomeSection.LyricHighlight))
        // Its partner (Recently Added) follows, through its own preset.
        assertEquals(1, oneUnit.unitsOf(HomeSection.RecentlyAdded))
        val reread = HomeLayout.reconcile(oneUnit.toPrefs())
        assertEquals(1, reread.unitsOf(HomeSection.LyricHighlight))
        assertEquals(HomeRowPreset.S, reread.rowsOf(HomeSection.LyricHighlight))
    }
}
