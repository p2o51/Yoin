package com.gpo.yoin.ui.shareelsewhere

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.shareelsewhere.ShareElsewhereFixtures.Scenario
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of Share elsewhere (not a check: skipped unless YOIN_RENDER_OUT names a folder): the five
 * scenarios (song, album, artist, versions, slow network, nothing found) in the app-tiles layout, as the sheet sits
 * over a page, into `<YOIN_RENDER_OUT>/tiles-<scenario>-<device>-<theme>-<lang>.png`, the re-pick sheet, and entry-motion frames
 * (`tiles-motion-<ms>ms.png`), and the tiles filling in place (`fill-*.png`).
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*ShareElsewhereRenders*'`
 */
/** One render per test (a fresh composition each), configured by the subclasses' qualifiers. */
abstract class ShareElsewhereRenderBase {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    protected fun render(
        device: String,
        theme: String,
        lang: String,
        widthDp: Int,
        heightDp: Int,
        scenario: Scenario,
        fullHeight: Boolean = false,
    ) {
        val dir = requireOut()
        val state = fixtures(dir).state(scenario)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                    SheetFrame(rises = false, fullHeight = fullHeight) { bottom ->
                        ShareElsewhereContent(state, ShareElsewhereActions(), bottomPadding = bottom)
                    }
                }
            }
        }
        settle()
        save(dir, "tiles-${scenario.key}-$device-$theme-$lang" + (if (fullHeight) "-fullheight" else ""))
    }

    /** A card's 搜索: the re-pick sheet over the panel, for [service] in [scenario]. */
    protected fun repick(scenario: Scenario, service: com.gpo.yoin.shared.openin.YoinMusicLinkService, theme: String) {
        val dir = requireOut()
        val state = fixtures(dir).state(scenario)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    SheetFrame(rises = false) { bottom ->
                        RepickContent(service, state, onSearch = {}, onPick = {}, onRetry = {}, bottomPadding = bottom)
                    }
                }
            }
        }
        settle()
        save(dir, "tiles-repick-${scenario.key}-phone-$theme-zh")
    }

    private fun settle() {
        repeat(6) {
            rule.mainClock.advanceTimeBy(500L)
            Thread.sleep(120)
        }
    }

    protected fun motion() {
        val dir = requireOut()
        val state = fixtures(dir).state(Scenario.Track)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    SheetFrame(rises = true) { bottom ->
                        ShareElsewhereContent(state, ShareElsewhereActions(), bottomPadding = bottom)
                    }
                }
            }
        }
        // The first frame only; covers load off-clock meanwhile, so the frames show motion, not the fetch.
        rule.mainClock.advanceTimeByFrame()
        Thread.sleep(500)
        var at = rule.mainClock.currentTime
        val start = at
        for (frame in MOTION_FRAMES) {
            rule.mainClock.advanceTimeBy(start + frame - at)
            at = start + frame
            Thread.sleep(120)
            save(dir, "tiles-motion-${frame}ms")
        }
    }

    /**
     * The tiles filling in (YOI-99), into `fill-*.png`: the panel at three moments (every tile searching; half
     * answered, out of order; every service answered, Deezer with nothing), on a window tall enough for every tile;
     * or ([fade]) one tile's answer fading in (`fill-fade-<ms>ms.png`) with the tiles around it held still, and
     * those frames side by side (`fill-fade-strip.png`, cropped to the tiles).
     */
    protected fun fill(heightDp: Int, fade: Boolean) {
        val dir = requireOut()
        val fixtures = fixtures(dir)
        val half = setOf(com.gpo.yoin.shared.openin.YoinMusicLinkService.AppleMusic, com.gpo.yoin.shared.openin.YoinMusicLinkService.Tidal, com.gpo.yoin.shared.openin.YoinMusicLinkService.LineMusic, com.gpo.yoin.shared.openin.YoinMusicLinkService.QQMusic)
        val fading = com.gpo.yoin.shared.openin.YoinMusicLinkService.NetEaseMusic
        var state by androidx.compose.runtime.mutableStateOf(fixtures.filling(emptySet(), linkReady = false))
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = heightDp) {
                    SheetFrame(rises = false, fullHeight = true) { bottom ->
                        ShareElsewhereContent(state, ShareElsewhereActions(), bottomPadding = bottom)
                    }
                }
            }
        }
        settle()
        if (!fade) save(dir, "fill-1-skeleton")
        state = fixtures.filling(half, linkReady = true)
        settle()
        if (!fade) {
            save(dir, "fill-2-half")
            state = fixtures.filling(fixtures.fillingServices.toSet(), linkReady = true, notFound = com.gpo.yoin.shared.openin.YoinMusicLinkService.Deezer)
            settle()
            save(dir, "fill-3-done")
            return
        }
        // One more answer: frames through its fade.
        state = fixtures.filling(half + fading, linkReady = true)
        val frames = mutableListOf<Bitmap>()
        var at = 0L
        for (frame in FADE_FRAMES) {
            rule.mainClock.advanceTimeBy(frame - at)
            at = frame
            Thread.sleep(120)
            frames += save(dir, "fill-fade-${frame}ms")
        }
        saveStrip(dir, frames)
    }

    /**
     * The panel as it opens (`bottom-0ms.png`, nothing answered) and once every service has (`bottom-done.png`),
     * with LINE MUSIC and QQ Music as the friends' apps: LINE MUSIC, which Yoin can't search, sits at the bottom with
     * the other such services from the first frame, and no tile moves between the two (YOI-99).
     */
    protected fun bottom() {
        val dir = requireOut()
        val fixtures = fixtures(dir)
        val friends = listOf(com.gpo.yoin.shared.openin.YoinMusicLinkService.LineMusic, com.gpo.yoin.shared.openin.YoinMusicLinkService.QQMusic)
        var state by androidx.compose.runtime.mutableStateOf(fixtures.filling(emptySet(), linkReady = false, friends = friends))
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 1400) {
                    SheetFrame(rises = false, fullHeight = true) { bottom ->
                        ShareElsewhereContent(state, ShareElsewhereActions(), bottomPadding = bottom)
                    }
                }
            }
        }
        rule.waitForIdle()
        save(dir, "bottom-0ms")
        state = fixtures.filling(
            fixtures.fillingServices.toSet(),
            linkReady = true,
            notFound = com.gpo.yoin.shared.openin.YoinMusicLinkService.Deezer,
            friends = friends,
        )
        settle()
        save(dir, "bottom-done")
    }

    /** [frames] side by side, cropped to the tiles' band, each labelled with its time. */
    private fun saveStrip(dir: File, frames: List<Bitmap>) {
        val first = frames.first()
        val top = (first.height * 0.24f).toInt()
        val bottom = (first.height * 0.78f).toInt()
        val gap = 24
        val label = 64
        val strip = Bitmap.createBitmap(frames.size * (first.width + gap) - gap, bottom - top + label, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(strip)
        canvas.drawColor(android.graphics.Color.WHITE)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        frames.forEachIndexed { i, bitmap ->
            val x = i * (first.width + gap)
            canvas.drawText("${FADE_FRAMES[i]} ms", x + 16f, 48f, text)
            canvas.drawBitmap(bitmap, android.graphics.Rect(0, top, bitmap.width, bottom), android.graphics.Rect(x, label, x + bitmap.width, label + bottom - top), null)
        }
        File(dir, "fill-fade-strip.png").outputStream().use { strip.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun save(dir: File, name: String): Bitmap {
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    private fun requireOut(): File {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        return dir
    }

    /** Covers drawn once into a cache folder beside the renders (gradients with a label, like the prototype's). */
    private fun fixtures(dir: File): ShareElsewhereFixtures {
        val covers = File(dir, ".covers").apply { mkdirs() }
        ShareElsewhereFixtures.Covers.forEach { (key, spec) ->
            val file = File(covers, "$key.png")
            if (!file.exists()) drawCover(file, spec.first, spec.second, spec.third)
        }
        return ShareElsewhereFixtures { key -> File(covers, "$key.png").takeIf { it.isFile }?.path }
    }

    private fun drawCover(file: File, from: Long, to: Long, label: String) {
        val size = 300
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), from.toInt(), to.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE6FFFFFF.toInt()
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.06f
        }
        canvas.drawText(label, 22f, size - 28f, text)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * The sheet as it opens over a page: the page dimmed by the scrim, then the sheet's surface (M3's 640dp cap on
     * wide windows) with its handle, 90% of the window tall. [rises]: it slides up on the spatial spring, as the
     * modal sheet does.
     */
    @Composable
    private fun SheetFrame(
        rises: Boolean,
        fullHeight: Boolean = false,
        content: @Composable (bottom: androidx.compose.ui.unit.Dp) -> Unit,
    ) {
        val rise = remember { Animatable(if (rises) 1f else 0f) }
        val spec = YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard)
        if (rises) LaunchedEffect(Unit) { rise.animateTo(0f, spec) }
        val statusBar = with(androidx.compose.ui.platform.LocalDensity.current) { StatusBarHeight.toPx() }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            FakePage()
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f * (1f - rise.value))),
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .fillMaxHeight(if (fullHeight) 1f else 0.9f)
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) {
                            placeable.place(0, (placeable.height * rise.value).toInt())
                        }
                    }
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                // The app's own top (ShareSheetTop): at full height the sheet's top is the window's, under the bar.
                ShareSheetTop(clearancePx = { sheetTopClearancePx(statusBar, if (fullHeight) 0f else Float.MAX_VALUE) }) {
                    content(16.dp)
                }
            }
            if (fullHeight) FakeStatusBar()
        }
    }

    /** A status bar over the window (time and icons), to show the sheet's content clears it at full height. */
    @Composable
    private fun FakeStatusBar() {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().height(StatusBarHeight).padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Text("12:30", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            repeat(3) {
                Box(
                    Modifier
                        .padding(start = 6.dp)
                        .size(12.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)),
                )
            }
        }
    }

    /** A few blocks for the page under the sheet, so the scrim reads as covering something. */
    @Composable
    private fun FakePage() {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Box(Modifier.offset(y = 40.dp).size(180.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
            Box(Modifier.offset(y = 60.dp).fillMaxWidth(0.6f).height(22.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh))
        }
    }

    private companion object {
        val StatusBarHeight = 36.dp
        val MOTION_FRAMES = listOf(60L, 140L, 240L, 400L, 700L)
        val FADE_FRAMES = listOf(0L, 40L, 80L, 120L, 160L, 200L, 260L, 340L, 500L)
    }
}

private fun jobs(scenarios: List<Scenario>): List<Array<Any>> = scenarios.map { arrayOf<Any>(it) }

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
class ShareElsewhereRendersPhoneLightZh(private val scenario: Scenario) : ShareElsewhereRenderBase() {
    @Test fun render() = render("phone", "light", "zh", 412, 915, scenario)

    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun params() = jobs(Scenario.entries)
    }
}

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
class ShareElsewhereRendersPhoneDarkZh(private val scenario: Scenario) : ShareElsewhereRenderBase() {
    @Test fun render() = render("phone", "dark", "zh", 412, 915, scenario)

    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun params() = jobs(Scenario.entries)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-notnight-xxhdpi")
class ShareElsewhereRendersPhoneLightEn : ShareElsewhereRenderBase() {
    @Test fun track() = render("phone", "light", "en", 412, 915, Scenario.Track)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
class ShareElsewhereRendersFullHeight : ShareElsewhereRenderBase() {
    @Test fun track() = render("phone", "light", "zh", 412, 915, Scenario.Track, fullHeight = true)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi", fontScale = 1.5f)
class ShareElsewhereRendersPhoneLargeText : ShareElsewhereRenderBase() {
    @Test fun track() = render("phonelarge", "light", "zh", 412, 915, Scenario.Track)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w915dp-h412dp-land-notnight-xhdpi")
class ShareElsewhereRendersPhoneLandscape : ShareElsewhereRenderBase() {
    @Test fun track() = render("phoneland", "light", "zh", 915, 412, Scenario.Track)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
class ShareElsewhereRendersTabletLightZh : ShareElsewhereRenderBase() {
    @Test fun track() = render("tablet", "light", "zh", 800, 1280, Scenario.Track)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
class ShareElsewhereRendersRepick : ShareElsewhereRenderBase() {
    @Test fun netEaseVersions() = repick(Scenario.Versions, com.gpo.yoin.shared.openin.YoinMusicLinkService.NetEaseMusic, "light")
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
class ShareElsewhereRendersMotion : ShareElsewhereRenderBase() {
    @Test fun frames() = motion()
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
class ShareElsewhereRendersFill : ShareElsewhereRenderBase() {
    @Test fun frames() = fill(heightDp = 915, fade = true)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w412dp-h1400dp-notnight-xxhdpi")
class ShareElsewhereRendersFillMoments : ShareElsewhereRenderBase() {
    @Test fun moments() = fill(heightDp = 1400, fade = false)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w412dp-h1400dp-notnight-xxhdpi")
class ShareElsewhereRendersBottom : ShareElsewhereRenderBase() {
    @Test fun moments() = bottom()
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp-notnight-xxhdpi", fontScale = 1.3f)
class ShareElsewhereRendersNarrowLargeEn : ShareElsewhereRenderBase() {
    @Test fun track() = render("narrowlarge", "light", "en", 360, 800, Scenario.Track)
}
