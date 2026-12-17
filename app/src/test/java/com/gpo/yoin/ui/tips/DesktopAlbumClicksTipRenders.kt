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
 * Review renders (not a check: skipped unless YOIN_RENDER_OUT names a folder) of D8's tip, the desktop layout's album
 * page, in Chinese: its page in Tips as the demo selects a song, plays one and opens a song's menu
 * (`d8-2-tip-<moment>-<theme>.png`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DesktopAlbumClicksTipRenders {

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
                        TipScreen(startTip = HomeBubbleTip.DesktopAlbumClicks, onBackClick = {}, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        // The script: a click selects row 1, a double click plays row 3, a hold on row 5 opens its menu.
        var now = 0L
        for ((at, moment) in listOf(1_700L to "selected", 3_600L to "played", 6_400L to "menu")) {
            while (now < at) {
                rule.mainClock.advanceTimeBy(100L)
                now += 100L
            }
            val shot = rule.onRoot().captureToImage().asAndroidBitmap()
            File(dir, "d8-2-tip-$moment-$theme.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
