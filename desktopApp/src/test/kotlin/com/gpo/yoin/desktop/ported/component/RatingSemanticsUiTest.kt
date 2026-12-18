package com.gpo.yoin.desktop.ported.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.SliderDecrement
import com.gpo.yoin.desktop.SliderIncrement
import com.gpo.yoin.desktop.MacSliderValues
import com.gpo.yoin.desktop.ScreenReader
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.desktop.theme.YoinVioletSeed
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import javax.accessibility.AccessibleAction

/**
 * YOI-140: the score bar for screen readers — read as the exact score ("8.5", not "8" or "85%"), adjustable 0–10 in
 * tenths, and set / incremented / decremented through the same commit as the pointer (a press and release of its own),
 * clamped at the ends; on the Mac an AXSlider with increment / decrement and no press, whose value's words come from
 * [MacSliderValues] (or, without that hook, from the name and an announcement per change).
 */
@OptIn(ExperimentalTestApi::class)
class RatingSemanticsUiTest {
    private var savedLocale: Locale = Locale.getDefault()
    private val spoken = mutableListOf<String>()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        ScreenReader.sink = { synchronized(spoken) { spoken += it } }
    }

    @AfterTest
    fun tearDown() {
        MacSliderValues.active = false
        ScreenReader.sink = null
        Locale.setDefault(savedLocale)
    }

    @Test
    fun should_snapAndStepInTenths_when_givenAnyValue() {
        assertEquals(7.0f, ratingSnapped(7.04f))
        assertEquals(8.5f, ratingSnapped(8.46f))
        assertEquals(10f, ratingSnapped(12f))
        assertEquals(0f, ratingSnapped(-1f))
        assertEquals(8.6f, ratingStepped(8.5f, +1))
        assertEquals(8.4f, ratingStepped(8.5f, -1))
        assertEquals(10f, ratingStepped(10f, +1))
        assertEquals(0f, ratingStepped(0f, -1))
        // Unrated counts from 0.0.
        assertEquals(0.1f, ratingStepped(null, +1))
        assertEquals(0f, ratingStepped(null, -1))
        // Float noise doesn't drift the grid: 0.7 + 0.1 is 0.8, not 0.70000005 + 0.1.
        assertEquals(0.8f, ratingStepped(0.7f, +1))
    }

    /** The album's Rate and comment: [live] follows the bar, committed on release (onInteraction false). */
    private class AlbumLike {
        var live by mutableStateOf(8.5f)
        val commits = mutableListOf<Float>()
        var pressed = false
    }

    private fun DesktopComposeUiTest.bar(album: AlbumLike) = setContent {
        YoinDesktopTheme(YoinVioletSeed, ThemeMode.LIGHT) {
            Box(Modifier.padding(16.dp)) {
                RatingSliderHorizontal(
                    rating = album.live.takeIf { it > 0f },
                    onChange = { album.live = it },
                    onInteraction = { active ->
                        album.pressed = active
                        if (!active) album.commits += album.live
                    },
                    modifier = Modifier.width(320.dp).testTag(BAR),
                )
            }
        }
    }

    private fun DesktopComposeUiTest.node(): SemanticsConfiguration = onNodeWithTag(BAR).fetchSemanticsNode().config

    private fun DesktopComposeUiTest.act(block: (SemanticsConfiguration) -> Unit) {
        runOnUiThread { block(node()) }
        mainClock.advanceTimeBy(100)
    }

    @Test
    fun should_readTheExactScore_when_theAlbumBarHoldsEightPointFive() = runDesktopComposeUiTest(400, 120) {
        val album = AlbumLike()
        bar(album)
        waitForIdle()
        val c = node()
        assertEquals(ProgressBarRangeInfo(8.5f, 0f..10f, steps = 99), c.getOrNull(SemanticsProperties.ProgressBarRangeInfo))
        assertEquals("8.5", c.getOrNull(SemanticsProperties.StateDescription))
        // The name carries it as well: macOS gets the name and a number it speaks rounded, not the state.
        assertEquals(listOf("Album score, 8.5"), c.getOrNull(SemanticsProperties.ContentDescription))
    }

    @Test
    fun should_commitThroughThePointersPath_when_setOrSteppedByAScreenReader() = runDesktopComposeUiTest(400, 120) {
        val album = AlbumLike()
        bar(album)
        waitForIdle()

        act { it[SemanticsActions.SetProgress].action!!(7.04f) }
        assertEquals(7.0f, album.live)
        assertEquals(listOf(7.0f), album.commits, "a set value is a press and release of its own: committed")
        assertEquals(false, album.pressed)
        assertEquals("7.0", node().getOrNull(SemanticsProperties.StateDescription))

        // VoiceOver's increment / decrement (AXIncrement / AXDecrement, see sliderSteps).
        act { it[SliderIncrement].action!!() }
        assertEquals(7.1f, album.live)
        act { it[SliderDecrement].action!!() }
        act { it[SliderDecrement].action!!() }
        assertEquals(6.9f, album.live)
        assertEquals(listOf(7.0f, 7.1f, 7.0f, 6.9f), album.commits)
        assertEquals(ProgressBarRangeInfo(6.9f, 0f..10f, steps = 99), node().getOrNull(SemanticsProperties.ProgressBarRangeInfo))
        assertEquals(listOf("Album score, 6.9"), node().getOrNull(SemanticsProperties.ContentDescription))
        assertEquals(listOf("7.0", "7.1", "7.0", "6.9"), synchronized(spoken) { spoken.toList() })

        // Held at the top.
        act { it[SemanticsActions.SetProgress].action!!(9.95f) }
        assertEquals(10f, album.live)
        act { it[SliderIncrement].action!!() }
        assertEquals(10f, album.live)
        assertEquals("10", node().getOrNull(SemanticsProperties.StateDescription))
    }

    @Test
    fun should_readNotRatedAndStepFromZero_when_theAlbumHasNoScore() = runDesktopComposeUiTest(400, 120) {
        val album = AlbumLike().apply { live = 0f }
        bar(album)
        waitForIdle()
        assertEquals("Not rated", node().getOrNull(SemanticsProperties.StateDescription))
        assertEquals(listOf("Album score, Not rated"), node().getOrNull(SemanticsProperties.ContentDescription))
        act { it[SliderIncrement].action!!() }
        assertEquals(0.1f, album.live)
        assertEquals("0.1", node().getOrNull(SemanticsProperties.StateDescription))
        // Back to 0: the album's clear, spoken as such.
        act { it[SliderDecrement].action!!() }
        assertEquals(0f, album.live)
        assertEquals("Not rated", node().getOrNull(SemanticsProperties.StateDescription))
        assertEquals(listOf("0.1", "Not rated"), synchronized(spoken) { spoken.toList() })
    }

    /**
     * The AccessibleAction list Compose desktop (1.13, ComposeAccessible.updateAccessibleActions) builds from a node:
     * these five actions in this order, OnClick always described "click", the others by their labels (none: left out).
     * JBR offers AXIncrement / AXDecrement for "increment" / "decrement" and performs them as actions 0 and 1.
     */
    private fun awtActions(c: SemanticsConfiguration): List<String> = buildList {
        c.getOrNull(SemanticsActions.OnClick)?.let { add(AccessibleAction.CLICK) }
        listOf(SemanticsActions.OnLongClick, SemanticsActions.Expand, SemanticsActions.Collapse, SemanticsActions.Dismiss)
            .forEach { key -> c.getOrNull(key)?.label?.let(::add) }
    }

    @Test
    fun should_offerIncrementThenDecrementAndNoPress_when_seenByTheMac() = runDesktopComposeUiTest(400, 120) {
        val album = AlbumLike()
        bar(album)
        waitForIdle()
        assertEquals(listOf(AccessibleAction.INCREMENT, AccessibleAction.DECREMENT), awtActions(node()))
        // A slider (Compose desktop: a range plus SetProgress), not a button.
        assertEquals(null, node().getOrNull(SemanticsProperties.Role))
        assertTrue(node().contains(SemanticsActions.SetProgress))
        // A leaf: the number drawn inside isn't an unnamed child VoiceOver would step into.
        assertEquals(emptyList(), onNodeWithTag(BAR).fetchSemanticsNode().children)
    }

    @Test
    fun should_giveVoiceOverTheScoresWords_when_theMacHookIsIn() = runDesktopComposeUiTest(400, 120) {
        MacSliderValues.active = true
        val album = AlbumLike()
        bar(album)
        waitForIdle()
        // Named without the number (VoiceOver reads the value's words beside it), the words the exact score.
        assertEquals(listOf("Album score"), node().getOrNull(SemanticsProperties.ContentDescription))
        assertEquals("8.5", MacSliderValues.wordsFor("Album score"))
        act { it[SliderIncrement].action!!() }
        assertEquals(8.6f, album.live)
        assertEquals("8.6", MacSliderValues.wordsFor("Album score"))
        act { it[SemanticsActions.SetProgress].action!!(0f) }
        assertEquals("Not rated", MacSliderValues.wordsFor("Album score"))
        // VoiceOver reads the new words itself: nothing announced over it.
        assertEquals(emptyList(), synchronized(spoken) { spoken.toList() })
    }

    @Test
    fun should_nameTheScoreInChinese_when_theLocaleIsChinese() = runDesktopComposeUiTest(400, 120) {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        val album = AlbumLike()
        bar(album)
        waitForIdle()
        assertEquals(listOf("专辑评分，8.5"), node().getOrNull(SemanticsProperties.ContentDescription))
        album.live = 0f
        waitForIdle()
        assertEquals("未评分", node().getOrNull(SemanticsProperties.StateDescription))
    }

    private companion object {
        const val BAR = "bar"
    }
}
