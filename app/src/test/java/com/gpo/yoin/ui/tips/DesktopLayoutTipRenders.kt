package com.gpo.yoin.ui.tips

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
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

/**
 * Review renders (not a check: skipped unless YOIN_RENDER_OUT names a folder) of the desktop layout's tip, in Chinese:
 * its page in Tips as the demo turns the setting on, opens a song's scrapbook, plays one and opens a song's menu
 * (`desktop-layout-tip-<moment>-<theme>.png`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DesktopLayoutTipRenders {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test
    fun light() = render("light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test
    fun dark() = render("dark")

    private fun render(theme: String) {
        val dir = System.getenv("YOIN_RENDER_OUT")?.let(::File)
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    CompositionLocalProvider(LocalTipReadStore provides InMemoryTipReadStore()) {
                        TipScreen(startTip = HomeBubbleTip.DesktopLayout, onBackClick = {}, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        var now = 0L
        for ((at, moment) in listOf(2_500L to "on", 7_500L to "selected", 10_500L to "played", 14_000L to "menu")) {
            while (now < at) {
                rule.mainClock.advanceTimeBy(100L)
                now += 100L
            }
            val shot = rule.onRoot().captureToImage().asAndroidBitmap()
            File(dir, "desktop-layout-tip-$moment-$theme.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
