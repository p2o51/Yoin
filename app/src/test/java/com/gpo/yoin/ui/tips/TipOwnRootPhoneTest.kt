package com.gpo.yoin.ui.tips

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.IntSize
import com.gpo.yoin.ui.component.WaveProgressBar
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The own-root demo phone lays out as the phone it stands for, in px of its own; the acted drag is a drag to the page. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w360dp-h800dp-xhdpi")
class TipOwnRootPhoneTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_layOutAPhoneAtItsOwnRoot_when_thePhoneHasOne() {
        val frame = DemoFrame()
        var at = -1f
        var size = IntSize.Zero
        rule.setContent {
            YoinTheme {
                DemoPhone(playing = false, script = {}, tall = true, ownRoot = true) {
                    DemoFrameReader(frame)
                    Box(
                        Modifier.fillMaxSize().onGloballyPositioned {
                            at = it.positionInRoot().x
                            size = it.size
                        },
                    )
                }
            }
        }
        rule.waitForIdle()
        assertEquals(0f, at)
        assertEquals(frame.size, size)
        // 412dp of the phone fill its frame, which is far smaller on the page.
        assertEquals(frame.size.width.toFloat(), 412f * frame.density.density, 1f)
        assertTrue(frame.density.density < 1f)
    }

    @Test
    fun should_previewAndNeverSeek_when_theDragIsActedOutAndCalledOff() {
        var acted by mutableStateOf<Float?>(null)
        val previews = mutableListOf<Float?>()
        var seeks = 0
        rule.setContent {
            YoinTheme {
                WaveProgressBar(
                    progress = 0.25f,
                    buffered = 1f,
                    durationMs = 200_000L,
                    onSeek = { seeks++ },
                    onScrubPreview = { previews += it },
                    actedScrub = { acted },
                    isPlaying = false,
                )
            }
        }
        rule.runOnIdle { acted = 0.5f }
        rule.waitForIdle()
        assertEquals(0.5f, previews.last())
        rule.runOnIdle { acted = null }
        rule.waitForIdle()
        assertEquals(null, previews.last())
        assertEquals(0, seeks)
    }
}
