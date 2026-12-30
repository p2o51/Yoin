package com.gpo.yoin.ui.library

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.inbox.InboxRenders
import com.gpo.yoin.ui.navigation.DetailNav3Transitions
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review frames of the way back to Library (YOI-234; not a check: skipped unless YOIN_RENDER_OUT names a folder): a
 * scrolled Apple Music library, then the frames after Back from a Blend, and after another account and back, while the
 * service hasn't answered again. Files: `<YOIN_RENDER_OUT>/<way>-<theme>-<step>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*LibraryBlendTripRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryBlendTripRenders {

    @get:Rule
    val rule = createComposeRule()

    @get:Rule
    val temp = TemporaryFolder()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @After
    fun tearDown() {
        DetailNav3Transitions.resetLoadedForTest()
        scope.cancel()
    }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun blendLight() = blend("light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun blendDark() = blend("dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun accountLight() = film("account-light", { switchTo("second") }, { switchTo("first") })

    private fun blend(theme: String) = film("blend-$theme", { openBlend() }, { back() })

    private fun film(name: String, leave: LibraryBlendTripStage.() -> Unit, comeBack: LibraryBlendTripStage.() -> Unit) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        DetailNav3Transitions.resetForTest(enabled = false)
        val covers = File(context.cacheDir, "library-trip-covers").apply { mkdirs() }
        val stage = LibraryBlendTripStage(
            scope = scope,
            folder = temp.root,
            cover = { InboxRenders.coverFile(covers, it.replace(' ', '-'), it.takeLast(3).toInt()) },
        )
        rule.setContent {
            YoinTheme { ProvidePreviewWindow(widthDp = 412, heightDp = 915) { stage.Content() } }
        }
        settle()
        rule.onNode(
            hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
        ).performScrollToNode(hasText("Album 060"))
        settle()
        shoot(dir, "$name-0-left")
        rule.runOnUiThread { stage.leave() }
        settle()
        shoot(dir, "$name-1-away")
        stage.answering = false
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { stage.comeBack() }
        var at = 0L
        for (ms in listOf(32L, 160L, 320L, 1_008L, 3_008L)) {
            while (at < ms) {
                rule.mainClock.advanceTimeBy(16)
                rule.waitForIdle()
                at += 16
            }
            shoot(dir, "$name-2-back-%04dms".format(ms))
        }
    }

    private fun settle() {
        repeat(6) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
        }
    }

    private fun shoot(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
