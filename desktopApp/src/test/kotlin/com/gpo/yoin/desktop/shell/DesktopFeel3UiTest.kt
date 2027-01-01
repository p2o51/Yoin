package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.LatencyProbe
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * YOI-61 phase 3 in the real composables: the wave seeks on the press and drags from the first pixel; moving the
 * pointer over Focus recomposes nothing; a toast's countdown recomposes nothing.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopFeel3UiTest {
    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private fun app(player: FakeDesktopPlayer = FakeDesktopPlayer()) = YoinApp(LocalStore(null), InMemorySecretStore(), NoTokens, player)

    private fun DesktopComposeUiTest.frames(ms: Long) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(16)
            t += 16
        }
    }

    @Test
    fun theWaveSeeksOnThePressAndDragsFromTheFirstPixel() = runDesktopComposeUiTest(600, 200) {
        mainClock.autoAdvance = false
        val seeks = mutableListOf<Float>()
        setContent {
            YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize()) {
                    SeekBar(0.1f, 200_000, { seeks += it }, Modifier.width(400.dp).testTag("wave"), isPlaying = false)
                }
            }
        }
        frames(100)
        val wave = onNodeWithTag("wave")
        wave.performMouseInput { moveTo(Offset(300f, center.y)); press() }
        frames(16)
        assertEquals(1, seeks.size, "the press seeks, before any release")
        assertEquals(0.75f, seeks.single(), 0.01f)
        // Two pixels: well inside Compose's drag slop, the playhead follows anyway.
        wave.performMouseInput { moveTo(Offset(302f, center.y)) }
        frames(16)
        wave.performMouseInput { moveTo(Offset(340f, center.y)) }
        frames(16)
        assertEquals(1, seeks.size, "dragging previews; only the release commits")
        wave.performMouseInput { release() }
        frames(16)
        assertEquals(2, seeks.size)
        assertEquals(0.85f, seeks.last(), 0.01f)
        // A press and release in place seeks once.
        wave.performMouseInput { moveTo(Offset(40f, center.y)); press() }
        frames(16)
        wave.performMouseInput { release() }
        frames(16)
        assertEquals(3, seeks.size)
        assertEquals(0.1f, seeks.last(), 0.01f)
    }

    @Test
    fun movingThePointerOverTheWaveRecomposesItsBubbleAlone() = runDesktopComposeUiTest(600, 200) {
        mainClock.autoAdvance = false
        setContent {
            YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize()) {
                    SeekBar(0.1f, 200_000, {}, Modifier.width(400.dp).testTag("wave"), isPlaying = false)
                }
            }
        }
        frames(100)
        val wave = onNodeWithTag("wave")
        wave.performMouseInput { moveTo(Offset(20f, center.y)) }
        frames(100)
        val before = LatencyProbe.countOf("wave")
        repeat(40) { i ->
            wave.performMouseInput { moveTo(Offset(30f + i * 8f, center.y)) }
            frames(16)
        }
        val moved = LatencyProbe.countOf("wave") - before
        assertTrue(moved <= 1, "40 pointer moves recomposed the wave $moved times")
    }

    @Test
    fun movingThePointerOverFocusRecomposesNothing() {
        val app = app()
        runDesktopComposeUiTest(1280, 820) {
            mainClock.autoAdvance = false
            setContent {
                YoinDesktopTheme(SEED, ThemeMode.DARK) {
                    Box(Modifier.fillMaxSize().testTag("stage")) { FocusMode(app, ShellLayout.compute(1280f, false, false)) }
                }
            }
            frames(500)
            val before = LatencyProbe.countOf("focus")
            repeat(60) { i ->
                onNodeWithTag("stage").performMouseInput { moveTo(Offset(200f + i * 10f, 300f + (i % 7) * 5f)) }
                frames(16)
            }
            val moved = LatencyProbe.countOf("focus") - before
            assertTrue(moved <= 1, "60 pointer moves recomposed Focus $moved times")
        }
    }

    /** YOI-167: at the top right Windows draws its own caption buttons; the tools stand clear of them, and the bar's key leaves. */
    @Test
    fun focusLeavesTheCaptionButtonsTheirRoomAndItsLeaveKeyLeaves() {
        val track = DesktopTrack("s-1", DesktopSource.SUBSONIC, "Paper Lanterns", "Kiri Ono", "Harbor Lights", null, 220_000)
        val app = app(FakeDesktopPlayer(DesktopPlaybackState(queue = listOf(track), index = 0, durationMs = 220_000)))
        app.focusMode = true
        val caption = 138f
        runDesktopComposeUiTest(960, 640) {
            mainClock.autoAdvance = false
            setContent {
                YoinDesktopTheme(SEED, ThemeMode.DARK) {
                    Box(Modifier.fillMaxSize().testTag("stage")) { FocusMode(app, ShellLayout.compute(960f, false, false), endInset = caption) }
                }
            }
            frames(1_200)
            fun point(y: Float) {
                onNodeWithTag("stage").performMouseInput { moveTo(Offset(400f, 300f)); moveTo(Offset(400f, y)) }
                frames(500)
            }
            point(20f)
            val right = onNodeWithTag(LyricsToolTags.PILL, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.right
            assertTrue(right <= 960f - caption, "the lyric tools end at $right, under the caption buttons")
            point(620f)
            onNodeWithTag(FocusTags.LEAVE, useUnmergedTree = true).performMouseInput { click(center) }
            frames(100)
            assertFalse(app.focusMode)
        }
    }

    @Test
    fun aToastCountsDownWithoutRecomposing() {
        val app = app()
        runDesktopComposeUiTest(800, 600) {
            mainClock.autoAdvance = false
            setContent { YoinDesktopTheme(SEED, ThemeMode.LIGHT) { ToastHost(app) } }
            app.showSnack("Hello", holdMs = 3_000)
            frames(400)
            val before = LatencyProbe.countOf("toast")
            frames(1_500)
            val during = LatencyProbe.countOf("toast") - before
            assertTrue(during <= 1, "the countdown recomposed the toast $during times in 1.5 s")
            frames(2_000)
            assertTrue(app.toasts.isEmpty(), "it still runs out")
        }
    }

    companion object {
        const val SEED = 0xFF6750A4.toInt()
    }
}
