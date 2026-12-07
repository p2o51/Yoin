package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.LayoutDirection
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The wide bar's now-playing pill (YOI-52, owner 2026-12-07): play / pause, next, shuffle and repeat
 * after the title, nothing else (no previous, no times, no progress line), set 40dp apart with
 * touch targets still reaching 48dp;
 * shuffle a switch and repeat a three-state button, both writing the play mode through the transport.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w800dp-h200dp-notnight")
class BarTransportKeysTest {

    @get:Rule
    val rule = createComposeRule()

    private class FakePlayer(start: PlayMode = PlayMode.RepeatAll) {
        val mode = MutableStateFlow(start)
        val writes = mutableListOf<PlayMode>()
        var toggles = 0
        var skips = 0
        val transport = BarTransport(
            onTogglePlayPause = { toggles++ },
            onSkipNext = { skips++ },
            onSetPlayMode = {
                writes += it
                mode.value = it
            },
            playMode = mode,
            initialPlayMode = { mode.value },
        )
    }

    private fun setBar(
        player: FakePlayer,
        progress: () -> Float = { 0.4f },
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                YoinTheme {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        YoinButtonGroup(
                            selectedSection = YoinSection.HOME,
                            currentTrackId = "subsonic:1",
                            currentTrackTitle = "Song",
                            currentTrackArtist = "Band",
                            currentTrackCoverArtUrl = null,
                            isPlaybackReady = true,
                            connectionErrorMessage = null,
                            playbackProgress = progress(),
                            isPlaying = true,
                            onHomeClick = {},
                            onNowPlayingClick = {},
                            onLibraryClick = {},
                            centered = true,
                            wideMargin = false,
                            transport = player.transport,
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private val keyLabels = listOf("Pause", "Skip next", "Shuffle", "Repeat")

    private fun keyBounds(): List<Rect> = keyLabels.map { label ->
        rule.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot
    }

    private fun keyLefts(): List<Float> = keyBounds().map { it.left }

    @Test
    fun should_orderTheKeysPlayNextShuffleRepeat_when_theWideBarShowsThem() {
        setBar(FakePlayer())
        val lefts = keyLefts()
        assertEquals("keys out of order: $lefts", lefts.sorted(), lefts)
    }

    @Test
    fun should_setTheKeysCompactly_when_theWideBarShowsThem() {
        // 51 on #505: "右边几个按钮紧凑一点儿" — 36–40dp between the symbols' centres, no wider.
        setBar(FakePlayer())
        val keys = keyBounds()
        val pitches = keys.map { it.center.x }.zipWithNext { a, b -> (b - a) / rule.density.density }
        pitches.forEach { assertTrue("pitch $it dp", it in 36f..40.5f) }
        // The boxes tile the row edge to edge, so every touch along it has exactly one key.
        keys.zipWithNext { a, b -> assertEquals(a.right, b.left, 0.5f) }
    }

    @Test
    fun should_landEachTapOnTheNearestKey_when_theTargetsOverlap() {
        val player = FakePlayer()
        setBar(player)
        val bounds = keyBounds()
        val dp = rule.density.density
        val y = bounds.first().center.y
        fun tap(x: Float, atY: Float = y) {
            rule.onRoot().performTouchInput { click(Offset(x, atY)) }
            rule.waitForIdle()
        }
        // Just either side of each shared edge: the key whose box holds the touch.
        tap(bounds[0].right - 2 * dp) // play
        tap(bounds[1].left + 2 * dp) // next
        tap(bounds[1].right - 2 * dp) // next
        tap(bounds[2].left + 2 * dp) // shuffle on
        tap(bounds[2].right - 2 * dp) // shuffle off
        tap(bounds[3].left + 2 * dp) // repeat one
        assertEquals(1, player.toggles)
        assertEquals(2, player.skips)
        assertEquals(listOf(PlayMode.Shuffle, PlayMode.RepeatAll, PlayMode.RepeatOne), player.writes)
        // Above the 44dp pill the targets still reach 48dp tall.
        tap(bounds[1].center.x, bounds[1].top - 1.5f * dp) // next
        assertEquals(3, player.skips)
    }

    @Test
    fun should_mirrorTheKeys_when_rightToLeft() {
        setBar(FakePlayer(), layoutDirection = LayoutDirection.Rtl)
        val lefts = keyLefts()
        assertEquals("keys not mirrored: $lefts", lefts.sortedDescending(), lefts)
    }

    @Test
    fun should_showNoPreviousKeyOrTimes_when_theWideBarShowsTheKeys() {
        setBar(FakePlayer())
        rule.onAllNodesWithContentDescription("Skip previous").assertCountEquals(0)
        // No "1:06" or "-2:54" beside the keys: nothing in the bar reads as a time.
        val texts = rule.onAllNodesWithText(":", substring = true).fetchSemanticsNodes()
        assertTrue("a time in the bar: $texts", texts.isEmpty())
    }

    @Test
    fun should_drawNoProgress_when_theWideBarShowsTheKeys() {
        var progress by mutableFloatStateOf(0.1f)
        setBar(FakePlayer(), progress = { progress })
        val early = rule.onRoot().captureToImage().asAndroidBitmap()
        progress = 0.9f
        rule.waitForIdle()
        val late = rule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("the pill draws the playhead (a line or the wash)", early.sameAs(late))
    }

    @Test
    fun should_toggleShuffle_when_itsKeyIsTapped() {
        val player = FakePlayer()
        setBar(player)
        val shuffle = rule.onNodeWithContentDescription("Shuffle")
        shuffle.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assert(isOff())
        shuffle.performClick()
        rule.waitForIdle()
        assertEquals(listOf(PlayMode.Shuffle), player.writes)
        shuffle.assert(isOn())
        shuffle.performClick()
        rule.waitForIdle()
        assertEquals(PlayMode.RepeatAll, player.writes.last())
        shuffle.assert(isOff())
    }

    @Test
    fun should_stepRepeatAllOneOff_when_itsKeyIsTapped() {
        val player = FakePlayer(PlayMode.Shuffle)
        setBar(player)
        val repeat = rule.onNodeWithContentDescription("Repeat")
        fun state() = repeat.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        repeat.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertEquals("Repeat all", state())
        repeat.performClick()
        rule.waitForIdle()
        assertEquals("Repeat one", state())
        repeat.performClick()
        rule.waitForIdle()
        assertEquals("Repeat off", state())
        repeat.performClick()
        rule.waitForIdle()
        assertEquals("Repeat all", state())
        // Shuffle rides along untouched.
        assertEquals(
            listOf(PlayMode.ShuffleRepeatOne, PlayMode.ShuffleRepeatOff, PlayMode.Shuffle),
            player.writes,
        )
        rule.onNodeWithContentDescription("Shuffle").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On),
        )
    }

    @Test
    fun should_callTheTransport_when_playOrNextIsTapped() {
        val player = FakePlayer()
        setBar(player)
        rule.onNodeWithContentDescription("Pause").performClick()
        rule.onNodeWithContentDescription("Skip next").performClick()
        rule.waitForIdle()
        assertEquals(1, player.toggles)
        assertEquals(1, player.skips)
    }

    @Test
    fun should_keepTheKeysOff_when_aPhoneBar() {
        val player = FakePlayer()
        rule.setContent {
            YoinTheme {
                YoinButtonGroup(
                    selectedSection = YoinSection.HOME,
                    currentTrackId = "subsonic:1",
                    currentTrackTitle = "Song",
                    currentTrackArtist = "Band",
                    currentTrackCoverArtUrl = null,
                    isPlaybackReady = true,
                    connectionErrorMessage = null,
                    playbackProgress = 0.4f,
                    isPlaying = true,
                    onHomeClick = {},
                    onNowPlayingClick = {},
                    onLibraryClick = {},
                    centered = false,
                    transport = player.transport,
                )
            }
        }
        rule.waitForIdle()
        keyLabels.forEach { rule.onAllNodesWithContentDescription(it).assertCountEquals(0) }
    }
}
