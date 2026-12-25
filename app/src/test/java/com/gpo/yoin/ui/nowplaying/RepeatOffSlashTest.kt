package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.symbols.YoinSymbolStrokeWidth
import com.gpo.yoin.ui.component.repeatOffSlash
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Repeat off's line: as heavy as the symbol's own lines, its gap cut in the symbol only, drawn from
 * the top-left. With YOIN_RENDER_OUT set it also writes the phone's button (merged, split and
 * shuffled) on repeat off, `play-mode-off-<theme>-<px per dp>.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RepeatOffSlashTest {

    @get:Rule
    val rule = createComposeRule()

    private var progress by mutableFloatStateOf(1f)

    @Test
    fun should_weigh_what_the_symbol_lines_do_when_drawn() {
        assertEquals(YoinSymbolStrokeWidth / 24f, YoinTokens.RepeatOffSlash.STROKE.toFloat(), 0f)
        val px = plate()
        // Across the middle, square to the line: green (behind), red (the symbol), the gap, the line.
        val line = acrossTheMiddle(px).count { it.blue > 0.5f && it.red < 0.5f }
        val cleared = acrossTheMiddle(px).count { it.red < 0.5f }
        assertEquals(PLATE * YoinTokens.RepeatOffSlash.STROKE.toFloat(), line * sqrt(2f), 3f)
        val halo = YoinTokens.RepeatOffSlash.STROKE * YoinTokens.RepeatOffSlash.HALO
        assertEquals(PLATE * halo.toFloat(), cleared * sqrt(2f), 3f)
    }

    @Test
    fun should_show_what_is_behind_in_the_gap_when_struck() {
        val px = plate()
        val gap = (PLATE * YoinTokens.RepeatOffSlash.STROKE * 0.8 / sqrt(2.0)).toInt()
        assertTrue("green shows", px[PLATE / 2 + gap, PLATE / 2 - gap].let { it.green > 0.9f && it.red < 0.1f })
    }

    @Test
    fun should_draw_from_the_top_left_when_part_way() {
        progress = 0.5f
        val half = plate()
        assertTrue("begun", half[PLATE / 4, PLATE / 4].blue > 0.9f)
        assertTrue("not there yet", half[PLATE * 3 / 4, PLATE * 3 / 4].red > 0.9f)
        progress = 0f
        rule.waitForIdle()
        assertTrue("repeat on: no line", pixels()[PLATE / 4, PLATE / 4].red > 0.9f)
    }

    /** A red square for a symbol, struck through in blue, over green. */
    private fun plate(): PixelMap {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.testTag(TAG).size(PLATE.dp).background(Color.Green)) {
                    Box(Modifier.size(PLATE.dp).repeatOffSlash(progress, Color.Blue).background(Color.Red))
                }
            }
        }
        rule.waitForIdle()
        return pixels()
    }

    private fun pixels(): PixelMap = rule.onNodeWithTag(TAG).captureToImage().toPixelMap()

    private fun acrossTheMiddle(px: PixelMap): List<Color> = (0 until PLATE).map { px[it, PLATE - 1 - it] }

    @Config(qualifiers = "w900dp-h900dp-notnight")
    @Test fun rendersLight() = renders("light")

    @Config(qualifiers = "w900dp-h900dp-night")
    @Test fun rendersDark() = renders("dark")

    private fun renders(theme: String) {
        val dir = System.getenv("YOIN_RENDER_OUT")?.let(::File)
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        var density by mutableFloatStateOf(5f)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalDensity provides Density(density)) {
                    Column(
                        modifier = Modifier
                            .testTag(TAG)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PlayModeButton(PlayMode.RepeatOff, {}, 56.dp, 92.dp, 28.dp)
                            PlayModeButton(PlayMode.ShuffleRepeatOff, {}, 56.dp, 92.dp, 28.dp)
                        }
                        PlayModeButton(
                            playMode = PlayMode.RepeatOff,
                            onSetPlayMode = {},
                            height = 56.dp,
                            splitWidth = 92.dp,
                            iconSize = 28.dp,
                            splitState = remember { mutableStateOf(true) },
                        )
                    }
                }
            }
        }
        for (d in listOf(5f, 2.625f)) {
            density = d
            Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeBy(1_000L)
            val bitmap = rule.onNodeWithTag(TAG).captureToImage().asAndroidBitmap()
            File(dir, "play-mode-off-$theme-$d.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    private companion object {
        const val PLATE = 240
        const val TAG = "slash"
    }
}
