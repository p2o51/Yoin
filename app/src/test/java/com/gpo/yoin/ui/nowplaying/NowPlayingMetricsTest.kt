package com.gpo.yoin.ui.nowplaying

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.rememberTextMeasurer
import com.gpo.yoin.ui.theme.YoinTheme
import androidx.compose.material3.MaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** The height budgets give the title's lines what text is really set at, at a larger system type too (a cut "g"). */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingMetricsTest(private val fontScale: Float) {

    companion object {
        @JvmStatic
        @Parameters(name = "type x {0}")
        fun scales() = listOf(arrayOf<Any>(1f), arrayOf<Any>(1.3f), arrayOf<Any>(2f))
    }

    @get:Rule
    val rule = createComposeRule()

    init {
        RuntimeEnvironment.setQualifiers("w412dp-h915dp-420dpi")
        RuntimeEnvironment.setFontScale(fontScale)
    }

    @Test
    fun should_giveALineItsWholeHeight() {
        var checked = 0
        rule.setContent {
            YoinTheme {
                val type = MaterialTheme.typography
                val measurer = rememberTextMeasurer()
                val density = LocalDensity.current
                listOf(type.displaySmall, type.headlineMedium, type.titleMedium).forEach { style ->
                    val room = with(density) { style.setDp(density, measurer).toPx() }
                    val set = measurer.measure("Evening", style, maxLines = 1).size.height
                    if (fontScale == 1f) {
                        assertEquals(with(density) { style.lineHeight.toPx() }, room, 0.01f)
                    } else {
                        assertTrue("$set px set in $room", room >= set - 0.01f)
                    }
                    checked++
                }
            }
        }
        rule.waitForIdle()
        assertTrue(checked > 0)
    }
}
