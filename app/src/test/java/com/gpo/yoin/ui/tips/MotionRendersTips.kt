package com.gpo.yoin.ui.tips

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.ui.home.HomeBubbleTip
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Review renders of a tip's Read button, there and back (skipped unless YOIN_RENDER_OUT names a folder). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w400dp-h800dp-notnight-mdpi")
class MotionRendersTips {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MotionTips")

    @Test fun readAndUnread() {
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", out != null)
        val dir = File(out!!, "tips-read").also { it.mkdirs() }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalTipReadStore provides InMemoryTipReadStore()) {
                    TipScreen(HomeBubbleTip.available().first(), onBackClick = {}, modifier = Modifier.fillMaxSize())
                }
            }
        }
        rule.mainClock.advanceTimeBy(500)
        var shot = 0
        repeat(2) {
            rule.onNodeWithText("Read").performClick()
            repeat(14) {
                rule.mainClock.advanceTimeBy(32)
                val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
                Goldens.saveRender(bitmap, File(dir, "tips-read-%02d.png".format(shot++)), golden = null)
            }
        }
    }
}
