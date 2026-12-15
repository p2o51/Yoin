package com.gpo.yoin.ui.memories.ledger

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.data.memory.MemoryLedgerView
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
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
 * YOI-96 review renders (not a check: skipped unless YOIN_RENDER_OUT names a folder): the All Memories page as
 * it ships ("now") beside three proposals for it ([LedgerProtoTimeline], [LedgerProtoMagazine],
 * [LedgerProtoWall]), over [LedgerProtoSamples]. Phone 393dp and tablet portrait 800dp, light and dark, Chinese,
 * plus the phone in English. Each frame is drawn tall so the whole page is in it; the boards crop the first
 * screen from it. Files are `<YOIN_RENDER_OUT>/<design>-<size>-<theme>-<lang>.png`; covers come from
 * YOIN_LEDGER_COVERS (`<name>-512.png`).
 *
 * `YOIN_RENDER_OUT=/path YOIN_LEDGER_COVERS=/path ./gradlew :app:testDebugUnitTest --tests '*MemoryLedgerProtoRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MemoryLedgerProtoRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private val covers: File? = System.getenv("YOIN_LEDGER_COVERS")?.let(::File)
    private lateinit var state: MemoryLedgerState

    // ── the page as it ships ─────────────────────────────────────────────────────────────────────────

    @Config(qualifiers = "zh-rCN-w393dp-h4800dp-notnight-xhdpi")
    @Test fun nowPhoneLightZh() = render("now", Phone, "light", "zh") { Now() }

    @Config(qualifiers = "zh-rCN-w393dp-h4800dp-night-xhdpi")
    @Test fun nowPhoneDarkZh() = render("now", Phone, "dark", "zh") { Now() }

    @Config(qualifiers = "zh-rCN-w800dp-h3200dp-notnight-xhdpi")
    @Test fun nowTabletLightZh() = render("now", Tablet, "light", "zh") { Now() }

    @Config(qualifiers = "zh-rCN-w800dp-h3200dp-night-xhdpi")
    @Test fun nowTabletDarkZh() = render("now", Tablet, "dark", "zh") { Now() }

    @Config(qualifiers = "w393dp-h4800dp-notnight-xhdpi")
    @Test fun nowPhoneLightEn() = render("now", Phone, "light", "en") { Now() }

    // The page's other two views, for the audit.
    @Config(qualifiers = "zh-rCN-w393dp-h4800dp-notnight-xhdpi")
    @Test fun nowCardsPhoneLightZh() = render("now-cards", Phone, "light", "zh") { Now(MemoryLedgerView.Cards) }

    @Config(qualifiers = "zh-rCN-w393dp-h4800dp-notnight-xhdpi")
    @Test fun nowListPhoneLightZh() = render("now-list", Phone, "light", "zh") { Now(MemoryLedgerView.List) }

    // ── A ──

    @Config(qualifiers = "zh-rCN-w393dp-h4800dp-notnight-xhdpi")
    @Test fun aPhoneLightZh() = render("a", Phone, "light", "zh") { LedgerProtoTimeline(proto()) }

    @Config(qualifiers = "zh-rCN-w393dp-h4800dp-night-xhdpi")
    @Test fun aPhoneDarkZh() = render("a", Phone, "dark", "zh") { LedgerProtoTimeline(proto()) }

    @Config(qualifiers = "zh-rCN-w800dp-h3200dp-notnight-xhdpi")
    @Test fun aTabletLightZh() = render("a", Tablet, "light", "zh") { LedgerProtoTimeline(proto()) }

    @Config(qualifiers = "zh-rCN-w800dp-h3200dp-night-xhdpi")
    @Test fun aTabletDarkZh() = render("a", Tablet, "dark", "zh") { LedgerProtoTimeline(proto()) }

    @Config(qualifiers = "w393dp-h4800dp-notnight-xhdpi")
    @Test fun aPhoneLightEn() = render("a", Phone, "light", "en") { LedgerProtoTimeline(proto()) }

    // ── B ──

    @Config(qualifiers = "zh-rCN-w393dp-h4800dp-notnight-xhdpi")
    @Test fun bPhoneLightZh() = render("b", Phone, "light", "zh") { LedgerProtoMagazine(proto()) }

    @Config(qualifiers = "zh-rCN-w393dp-h4800dp-night-xhdpi")
    @Test fun bPhoneDarkZh() = render("b", Phone, "dark", "zh") { LedgerProtoMagazine(proto()) }

    @Config(qualifiers = "zh-rCN-w800dp-h3200dp-notnight-xhdpi")
    @Test fun bTabletLightZh() = render("b", Tablet, "light", "zh") { LedgerProtoMagazine(proto()) }

    @Config(qualifiers = "zh-rCN-w800dp-h3200dp-night-xhdpi")
    @Test fun bTabletDarkZh() = render("b", Tablet, "dark", "zh") { LedgerProtoMagazine(proto()) }

    @Config(qualifiers = "w393dp-h4800dp-notnight-xhdpi")
    @Test fun bPhoneLightEn() = render("b", Phone, "light", "en") { LedgerProtoMagazine(proto()) }

    // ── C ──

    @Config(qualifiers = "zh-rCN-w393dp-h4800dp-notnight-xhdpi")
    @Test fun cPhoneLightZh() = render("c", Phone, "light", "zh") { LedgerProtoWall(proto()) }

    @Config(qualifiers = "zh-rCN-w393dp-h4800dp-night-xhdpi")
    @Test fun cPhoneDarkZh() = render("c", Phone, "dark", "zh") { LedgerProtoWall(proto()) }

    @Config(qualifiers = "zh-rCN-w800dp-h3200dp-notnight-xhdpi")
    @Test fun cTabletLightZh() = render("c", Tablet, "light", "zh") { LedgerProtoWall(proto()) }

    @Config(qualifiers = "zh-rCN-w800dp-h3200dp-night-xhdpi")
    @Test fun cTabletDarkZh() = render("c", Tablet, "dark", "zh") { LedgerProtoWall(proto()) }

    @Config(qualifiers = "w393dp-h4800dp-notnight-xhdpi")
    @Test fun cPhoneLightEn() = render("c", Phone, "light", "en") { LedgerProtoWall(proto()) }

    // ── scenes ───────────────────────────────────────────────────────────────────────────────────────

    private fun proto() = protoLedger(state, LedgerProtoSamples.aiTitles)

    @Composable
    private fun Now(view: MemoryLedgerView = MemoryLedgerView.Timeline) {
        MemoryLedgerScreen(
            state = state,
            viewState = remember { mutableStateOf(view) },
            onBackClick = {},
            onOpenAlbum = {},
            drivesStatusBar = false,
            modifier = Modifier.fillMaxSize(),
        )
    }

    private class Size(val name: String, val widthDp: Int, val heightDp: Int)

    private fun render(design: String, size: Size, theme: String, lang: String, content: @Composable () -> Unit) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        // A plain loader: the app's own decodes off a path the native graphics can't take in a test JVM.
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        state = LedgerProtoSamples.state(
            LedgerProtoSamples.coverUrls(covers, File(context.cacheDir, "yoi96-covers")),
        )
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides MotionProfile.Full) {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = size.widthDp, heightDp = size.heightDp) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
                    }
                }
            }
        }
        repeat(8) {
            rule.mainClock.advanceTimeBy(1_000L)
            Thread.sleep(200)
        }
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$design-${size.name}-$theme-$lang.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private companion object {
        val Phone = Size("phone", 393, 4800)
        val Tablet = Size("tablet", 800, 3200)
    }
}
