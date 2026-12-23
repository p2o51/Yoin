package com.gpo.yoin.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Library's split pill is never empty: folding away in the row, or opening under reduced motion. */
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

    @Test
    fun should_openWithItsPartsAtOnce_when_motionIsReduced() {
        rule.mainClock.autoAdvance = false
        selected = LibraryTab.All
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides MotionProfile.AdaptiveReduced) {
                YoinTheme {
                    Box {
                        val on = selected == LibraryTab.Playlists
                        LibraryTabChip(
                            label = "Playlists",
                            selected = on,
                            onClick = {},
                            parts = if (on) LibraryTabParts(listOf("All", "By You"), 1, {}, "test") else null,
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        fun part() = rule.onNodeWithText("By You", useUnmergedTree = true).getUnclippedBoundsInRoot()
        fun partColours(): Int {
            val image = rule.onRoot().captureToImage().asAndroidBitmap()
            val scale = rule.density.density
            val at = part()
            val y = ((at.top + at.bottom).value / 2 * scale).toInt()
            return ((at.left.value * scale).toInt()..(at.right.value * scale).toInt())
                .map { image.getPixel(it, y) }.toSet().size
        }
        selected = LibraryTab.Playlists
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val first = part()
        assertTrue("the first frame shows the pill empty", partColours() > 3)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals("the pill has its width at once", part(), first)
    }
}
