package com.gpo.yoin.ui.memories.showcase

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.memories.copy.MemoryFooterStats
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The bar's last-heard day and the diary's two numerals stand whole, with and without a year in the date. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h914dp")
class MemoriesYearDatesTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_show_dates_whole_when_they_are_this_years() = check("Nov 23")

    @Test
    fun should_show_dates_whole_with_their_year_when_they_are_last_years() = check("Nov 23, 2026")

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h914dp")
    fun should_show_chinese_dates_whole_with_their_year_when_they_are_last_years() = check("2026年11月23日")

    private fun check(date: String) {
        var width by mutableStateOf(320)
        var scale by mutableStateOf(1f)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                YoinTheme {
                    Column {
                        // the bar's slot on a phone: the pill before it, six dots after it
                        val slot = width.dp - MemoriesBarInsets.Phone.slotAStart - slotEndInset(6)
                        Box(Modifier.testTag("bar").width(slot)) {
                            LastHeardLine(stringResource(R.string.mem_topbar_last_heard, date), date)
                        }
                        Box(Modifier.testTag("foot").width(width.dp - 48.dp)) {
                            DiaryStats(MemoryFooterStats(128, "", 39, ""), date)
                        }
                    }
                }
            }
        }
        for (w in listOf(320, 360, 392, 411, 800)) {
            for (s in listOf(1f, 1.3f, 2f)) {
                rule.runOnIdle {
                    width = w
                    scale = s
                }
                val where = "$w dp at $s"
                for (tag in listOf("bar", "foot")) {
                    val box = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
                    val texts = box.texts()
                    assertEquals("$tag, $where", 1, texts.count { (words, _) -> date in words })
                    texts.forEach { (words, node) ->
                        val layout = node.layout()
                        assertFalse("$words cut, $where", layout.didOverflowHeight)
                        if (tag == "bar") {
                            val room = box.boundsInRoot.width + 0.5f
                            assertTrue("$words cut, $where", layout.multiParagraph.maxIntrinsicWidth <= room)
                        }
                        assertTrue(
                            "$words inside $tag, $where",
                            node.boundsInRoot.left >= 0f && node.boundsInRoot.right <= box.boundsInRoot.right + 0.5f,
                        )
                    }
                }
            }
        }
    }

    private fun SemanticsNode.texts(): List<Pair<String, SemanticsNode>> = children.flatMap { child ->
        val words = child.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
        listOfNotNull(words?.let { it to child }) + child.texts()
    }

    private fun SemanticsNode.layout(): TextLayoutResult = mutableListOf<TextLayoutResult>().also { results ->
        config[SemanticsActions.GetTextLayoutResult].action!!(results)
    }.single()
}
