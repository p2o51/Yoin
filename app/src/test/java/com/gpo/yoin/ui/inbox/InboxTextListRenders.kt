package com.gpo.yoin.ui.inbox

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.inbox.image.CopiedText
import com.gpo.yoin.shared.openin.YoinCopiedTextReader
import com.gpo.yoin.shared.openin.YoinTextSongRule
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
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
 * Review renders of a text's page (YOI-226), for its ticks: none on, on their way, all on, on their way back. Not a check:
 * skipped unless YOIN_RENDER_OUT names a folder. Files: `text-ticks-<theme>-<when>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxTextListRenders' -Pyoin.desktop=false`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxTextListRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun light() = shots("light", MotionProfile.Full)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun dark() = shots("dark", MotionProfile.Full)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun reduced() = shots("light-reduced", MotionProfile.AdaptiveReduced)

    private fun shots(name: String, profile: MotionProfile) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        val answer = answer()
        val on = CopiedText.of(answer, YoinCopiedTextReader.split(answer, YoinTextSongRule.Auto), YoinTextSongRule.Auto)
        val none = on.copy(lines = on.lines.map { it.copy(picked = false) })
        var text by mutableStateOf(none)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalMotionProfile provides profile) {
                    Page(text)
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        shot("$name-0off")
        text = on
        rule.waitForIdle()
        var now = 0L
        for (at in listOf(48L, 96L, 144L, 208L, 288L)) {
            rule.mainClock.advanceTimeBy(at - now)
            now = at
            shot("$name-1on-${at}ms")
        }
        rule.mainClock.advanceTimeBy(2_000)
        shot("$name-2on")
        text = none
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(80)
        shot("$name-3back-80ms")
    }

    @Composable
    private fun Page(text: CopiedText, opened: Int = -1) =
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            InboxTextListContent(InboxTextListDraft(null, text, id = "text"), InboxTextListActions(), Modifier.padding(top = 48.dp, bottom = 24.dp), opened)
        }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun lettersZh() = letters("zh")

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxhdpi")
    @Test fun lettersEn() = letters("en")

    /** A line opened, as the letters grow. */
    private fun letters(name: String) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        val answer = answer()
        val text = CopiedText.of(answer, YoinCopiedTextReader.split(answer, YoinTextSongRule.Auto), YoinTextSongRule.Auto).toggled(2)
        var scale by mutableStateOf(1f)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) { YoinTheme { Page(text, opened = 0) } }
        }
        for (now in listOf(1f, 1.3f, 2f)) {
            scale = now
            rule.waitForIdle()
            shot("letters-$name-$now")
        }
    }

    private fun answer() = Songs.mapIndexed { i, (title, artist) -> "${i + 1}. $title / $artist" }.joinToString("\n")

    private fun shot(name: String) = File(out!!.apply { mkdirs() }, "text-ticks-$name.png").outputStream().use {
        rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
    }

    private companion object {
        val Songs = listOf(
            "Glass Harbour" to "Half Lantern", "夜を渡る傘" to "柊そら", "Slow Ferry" to "Marlow Pines", "慢车之夜" to "林见川",
            "Paper Moonrise" to "Otto Vale", "Cedar Smoke" to "June Alder", "踊る影法師" to "水野ハル", "Seventh Window" to "The Paper Lamps",
            "把月亮寄给你" to "周未央", "Low Tide" to "Mara Lind", "雨の駅" to "白瀬ナギ", "Copper Fields" to "North Lamp",
        )
    }
}
