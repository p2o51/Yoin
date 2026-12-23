package com.gpo.yoin.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A split pill folding away in Library's row keeps its parts on every frame until they are gone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w400dp-h64dp-notnight-xhdpi")
class LibraryTabChipFoldTest {

    @get:Rule
    val rule = createComposeRule()

    private var selected by mutableStateOf(LibraryTab.Playlists)

    /** How many colours the pill shows from its › through its first part: one is the empty pill. */
    private fun colours(): Int {
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        return (290..390).map { image.getPixel(it, 48 * image.width / 800) }.toSet().size
    }

    @Test
    fun should_keepThePartsOnEveryFrame_when_theViewIsCleared() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                LibraryFilterRow(
                    tabs = LibraryTab.Chips,
                    selectedTab = selected,
                    label = { it.name },
                    onTabSelected = { selected = it },
                    parts = { tab ->
                        if (tab == LibraryTab.Playlists) LibraryTabParts(listOf("All", "By You"), 1, {}, "test") else null
                    },
                )
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue("the parts are there at rest", colours() > 3)
        rule.onNodeWithContentDescription("Clear", substring = true).performClick()
        repeat(6) { frame ->
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            assertTrue("frame $frame shows the pill empty", colours() > 3)
        }
    }
}
