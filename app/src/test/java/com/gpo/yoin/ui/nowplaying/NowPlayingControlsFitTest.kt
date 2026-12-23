package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.gpo.yoin.player.PlayMode
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 断点交接 §3.3: on a 240dp column at font scale 1.3 no Now Playing control is
 * clipped or dropped — all three pills stay (folded to icons), and the
 * play-mode button keeps its full circle at the row's end.
 */
@RunWith(RobolectricTestRunner::class)
class NowPlayingControlsFitTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_keepAllThreePills_when_columnIs240dpAtFontScale1_3() {
        rule.setContent {
            YoinTheme {
                DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(1.3f)) {
                    Box(modifier = Modifier.width(NarrowColumn)) {
                        BottomPills(
                            onQueueClick = {},
                            onDevicesClick = {},
                            onWriteClick = {},
                        )
                    }
                }
            }
        }
        listOf("Queue", "Devices", "Write").forEach { label ->
            val node = rule.onNodeWithContentDescription(label)
            node.assertIsDisplayed()
            assertTrue("$label ends inside the column", node.getBoundsInRoot().right <= NarrowColumn)
        }
    }

    @Test
    fun should_keepPlayModeWhole_when_columnIs240dpAtFontScale1_3() {
        rule.setContent {
            YoinTheme {
                DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(1.3f)) {
                    Box(modifier = Modifier.width(NarrowColumn)) {
                        PlaybackControls(
                            isPlaying = true,
                            onTogglePlayPause = {},
                            onSkipNext = {},
                            onSkipPrevious = {},
                            positionMs = 0L,
                            durationMs = 200_000L,
                            progress = 0f,
                            buffered = 0f,
                            onSeek = {},
                            playInteractionSource = remember { MutableInteractionSource() },
                            nextInteractionSource = remember { MutableInteractionSource() },
                            playPressed = false,
                        )
                    }
                }
            }
        }
        val playMode = rule.onNodeWithContentDescription("Play mode")
        playMode.assertIsDisplayed()
        val bounds = playMode.getBoundsInRoot()
        assertTrue("play mode ends inside the column", bounds.right <= NarrowColumn)
        // At rest a whole circle: 56, or the 48 step — never squeezed below it.
        val height = (bounds.bottom - bounds.top).value
        val width = (bounds.right - bounds.left).value
        assertTrue("play mode keeps a whole height ($height dp)", height >= 47.5f && height <= 56.5f)
        assertTrue("play mode is a circle at rest ($width × $height dp)", kotlin.math.abs(width - height) < 1f)
        rule.onNodeWithContentDescription("Skip next").assertIsDisplayed()
    }

    @Test
    fun should_stepTheModeOnATap_and_switchOneAxisPerSegment_when_split() {
        val set = mutableListOf<PlayMode>()
        rule.setContent {
            YoinTheme {
                Box(modifier = Modifier.width(400.dp)) {
                    PlaybackControls(
                        isPlaying = true,
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        positionMs = 0L,
                        durationMs = 200_000L,
                        progress = 0f,
                        buffered = 0f,
                        onSeek = {},
                        playInteractionSource = remember { MutableInteractionSource() },
                        nextInteractionSource = remember { MutableInteractionSource() },
                        playPressed = false,
                        playMode = PlayMode.Shuffle,
                        onSetPlayMode = { set += it },
                    )
                }
            }
        }
        // The round button: a tap steps to the next mode.
        rule.onNodeWithContentDescription("Play mode").performClick()
        rule.runOnIdle { assertEquals(listOf(PlayMode.ShuffleRepeatOne), set) }

        // A long-press splits it; each segment switches only its own axis.
        rule.onNodeWithContentDescription("Play mode").performTouchInput { longClick() }
        rule.onNodeWithContentDescription("Repeat").performClick()
        rule.onNodeWithContentDescription("Shuffle").performClick()
        rule.runOnIdle {
            assertEquals(
                listOf(PlayMode.ShuffleRepeatOne, PlayMode.ShuffleRepeatOne, PlayMode.RepeatAll),
                set,
            )
        }
    }

    @Test
    fun should_keepFullControls_when_columnIsWide() {
        val wide = fitPlaybackControls(
            maxWidth = 400.dp,
            controlSize = 56.dp,
            playTextWidth = 72.dp,
        )
        assertEquals(PlaybackControlsFit(56.dp, 1f), wide)
        assertEquals(playModeNaturalWidth(56.dp), wide.playModeWidth)
    }

    @Test
    fun should_shrinkPaddingFirst_then_controls_when_columnNarrows() {
        // PLAY 72 × 1.1 + 48 padding, NEXT 56, two 8dp gaps, play mode 91.6 → 291.
        val padded = fitPlaybackControls(275.dp, 56.dp, playTextWidth = 72.dp)
        assertEquals(PlaybackControlsFit(56.dp, 0.5f), padded)
        val stepped = fitPlaybackControls(250.dp, 56.dp, playTextWidth = 72.dp)
        assertEquals(PlaybackControlsFit(48.dp, 0.5f), stepped)
        assertEquals(playModeNaturalWidth(48.dp), stepped.playModeWidth)
    }

    @Test
    fun should_narrowPlayModeButNotBelowItsMinimum_when_columnIsTight() {
        val tight = fitPlaybackControls(230.dp, 56.dp, playTextWidth = 72.dp)
        assertEquals(48.dp, tight.controlSize)
        assertTrue(tight.playModeWidth < playModeNaturalWidth(48.dp))
        assertTrue(tight.playModeWidth >= playModeMinWidth(48.dp))
        val starved = fitPlaybackControls(150.dp, 56.dp, playTextWidth = 72.dp)
        assertEquals(playModeMinWidth(48.dp), starved.playModeWidth)
    }

    @Test
    fun should_setTheWordSmaller_onlyWhereTheKeyIsTooNarrowForIt() {
        assertEquals(1f, wordFitScale(word = 100, room = 100), 0f)
        assertEquals(1f, wordFitScale(word = 100, room = 160), 0f)
        assertEquals(0.75f, wordFitScale(word = 100, room = 75), 0f)
    }

    private companion object {
        val NarrowColumn = 240.dp
    }
}
