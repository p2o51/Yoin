package com.gpo.yoin.ui.tips

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.component.FloatingActionsBox
import com.gpo.yoin.ui.component.SeamTopPreference
import com.gpo.yoin.ui.component.SeamTopStyle
import com.gpo.yoin.ui.component.floatingActionsField
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.HomeBubbleTip
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Regression test for YOI-68: TipScreen wraps TipIllustration in [seamDissolve] inside a
 * [floatingActionsField]. When the outer print lifts text (e.g. Dots / Cookie scroll edge at rest,
 * or any style near the bottom field), [seamFade] nodes inside [DemoPhone] must NOT escape the
 * demo phone's scale layer and clip bounds to draw unscaled on top of the outer tip page.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TipDemoSeamIsolationTest {

    @get:Rule
    val rule = createComposeRule()

    @After
    fun resetStyle() {
        SeamTopPreference.preview(null)
    }

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxhdpi")
    @Test
    fun should_keepSeamFadeInsideDemoPhoneBounds_when_outerTipIllustrationLiftsText() {
        val stageBg = Color(0xFFFFFFFF)
        val leakColor = Color(0xFFFF00FF)
        var style by mutableStateOf(SeamTopStyle.Dots)
        SeamTopPreference.preview(style)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            key(style) {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                        val scroll = rememberScrollState()
                        FloatingActionsBox(
                            modifier = Modifier.fillMaxSize().background(stageBg),
                            actions = { _ -> },
                        ) { _ ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .floatingActionsField(scroll, stageBg)
                                    .verticalScroll(scroll),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(stageBg)
                                            .padding(vertical = 16.dp)
                                            .seamDissolve()
                                            .testTag("stage"),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        DemoPhone(playing = false, script = {}) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .verticalScroll(rememberScrollState()),
                                            ) {
                                                Column(modifier = Modifier.fillMaxWidth()) {
                                                    Box(
                                                        modifier = Modifier
                                                            .padding(top = 120.dp)
                                                            .fillMaxWidth()
                                                            .height(220.dp)
                                                            .seamFade()
                                                            .background(leakColor),
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .padding(top = 420.dp)
                                                            .fillMaxWidth()
                                                            .height(120.dp)
                                                            .seamFade()
                                                            .background(leakColor),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(200.dp)
                                            .background(stageBg)
                                            .testTag("belowStage"),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        val leakArgb = leakColor.toArgb()
        for (targetStyle in listOf(SeamTopStyle.Dots, SeamTopStyle.Cookie)) {
            SeamTopPreference.preview(targetStyle)
            style = targetStyle
            rule.mainClock.advanceTimeBy(200)
            rule.waitForIdle()

            val stageBitmap = rule.onNodeWithTag("stage").captureToImage().asAndroidBitmap()
            val belowBitmap = rule.onNodeWithTag("belowStage").captureToImage().asAndroidBitmap()

            var leakedOnRight = 0
            for (y in 0 until stageBitmap.height) {
                for (x in (stageBitmap.width * 0.85f).toInt() until stageBitmap.width) {
                    if (stageBitmap.getPixel(x, y) == leakArgb) leakedOnRight++
                }
            }
            assertEquals("[$targetStyle] Inner seamFade leaked past the right edge of DemoPhone", 0, leakedOnRight)

            var leakedBelow = 0
            for (y in 0 until belowBitmap.height) {
                for (x in 0 until belowBitmap.width) {
                    if (belowBitmap.getPixel(x, y) == leakArgb) leakedBelow++
                }
            }
            assertEquals("[$targetStyle] Inner seamFade leaked below DemoPhone onto the tip page", 0, leakedBelow)
        }
    }

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxhdpi")
    @Test
    fun should_renderAffectedTipsCleanlyUnderDotsStyle() {
        SeamTopPreference.preview(SeamTopStyle.Dots)
        val outDir = System.getenv("YOIN_RENDER_OUT")?.let(::File)?.also { it.mkdirs() }
        val targets = if (outDir != null) {
            listOf(
                HomeBubbleTip.Inbox,
                HomeBubbleTip.AlbumAbout,
                HomeBubbleTip.LibraryKindFilter,
                HomeBubbleTip.KeyboardShortcuts,
                HomeBubbleTip.VolumeLeveling,
                HomeBubbleTip.LibraryRefresh,
                HomeBubbleTip.AiServices,
            )
        } else {
            listOf(HomeBubbleTip.AlbumAbout, HomeBubbleTip.AiServices)
        }

        var currentTip by mutableStateOf(targets.first())
        rule.mainClock.autoAdvance = false
        rule.setContent {
            key(currentTip) {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                        CompositionLocalProvider(LocalTipReadStore provides InMemoryTipReadStore()) {
                            TipScreen(
                                startTip = currentTip,
                                onBackClick = {},
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }

        for (tip in targets) {
            currentTip = tip
            repeat(4) {
                rule.mainClock.advanceTimeBy(100)
                rule.waitForIdle()
            }
            val shot = rule.onRoot().captureToImage().asAndroidBitmap()
            if (outDir != null) {
                File(outDir, "yoi68-${tip.name}.png").outputStream().use {
                    shot.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
            // The outer 8px screen margin along the illustration band must remain pure surface background:
            // no unscaled inner card or text may bleed past TipIllustration to the screen edge.
            val edgeX = shot.width - 8
            val bgPixel = shot.getPixel(edgeX, 40)
            var leaked = 0
            for (y in (shot.height * 0.16f).toInt() until (shot.height * 0.56f).toInt()) {
                if (shot.getPixel(edgeX, y) != bgPixel) leaked++
            }
            assertTrue("[$tip] Expected clean outer screen margin, found $leaked leaked edge pixels", leaked == 0)
        }
    }
}
