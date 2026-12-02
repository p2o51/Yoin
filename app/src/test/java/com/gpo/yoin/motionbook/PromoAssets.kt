package com.gpo.yoin.motionbook

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MotionScheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.graphics.shapes.Morph
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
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
 * Motion book promo: the raw material the promo cut is composited from, taken from the app itself —
 * the Yoin mark (the launcher foreground vector), the loading indicator recorded at 4x, the Material
 * shapes Yoin draws with as exact morph cubics (androidx.graphics.shapes Morph, start and end matched,
 * so a lerp of control points IS the morph), and YoinMotion's springs sampled per millisecond.
 * Not a check: skipped unless YOIN_MOTION_OUT is set. Output: `<YOIN_MOTION_OUT>/promo/assets/`.
 *
 * `YOIN_MOTION_OUT=/path/motion-book ./gradlew :app:testDebugUnitTest --tests '*PromoAssets'`
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PromoAssets {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? get() = MotionStage.outRoot?.let { File(it, "promo/assets").apply { mkdirs() } }

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun mark() {
        val dir = out
        assumeTrue("YOIN_MOTION_OUT not set", dir != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        for ((name, res) in listOf(
            "mark" to R.drawable.ic_yoin_launcher_foreground,
            "mark_mono" to R.drawable.ic_yoin_launcher_monochrome,
        )) {
            val drawable = checkNotNull(ContextCompat.getDrawable(context, res))
            val bitmap = Bitmap.createBitmap(2048, 2048, Bitmap.Config.ARGB_8888)
            drawable.setBounds(0, 0, 2048, 2048)
            drawable.draw(Canvas(bitmap))
            File(dir!!, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun springs() {
        val dir = out
        assumeTrue("YOIN_MOTION_OUT not set", dir != null)
        val expressive = MotionScheme.expressive()
        val specs = listOf(
            "expressive_fast_spatial" to YoinMotion.fastSpatialSpec<Float>(YoinMotionRole.Expressive, expressive),
            "expressive_default_spatial" to YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Expressive, expressive),
            "expressive_slow_spatial" to YoinMotion.slowSpatialSpec<Float>(YoinMotionRole.Expressive, expressive),
            "standard_default_spatial" to YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard, expressive),
            "stage_settle" to YoinMotion.stageSettleSpring<Float>(),
            "translation_unroll" to YoinMotion.translationUnrollSpring<Float>(),
        ).map { (name, spec) ->
            name to TargetBasedAnimation(spec, Float.VectorConverter, 0f, 1f)
        }
        File(dir!!, "springs.csv").printWriter().use { csv ->
            csv.println("time_ms," + specs.joinToString(",") { it.first })
            for (t in 0..2000) {
                csv.println("$t," + specs.joinToString(",") { it.second.getValueFromNanos(t * 1_000_000L).toString() })
            }
        }
    }

    @Test fun shapes() {
        val dir = out
        assumeTrue("YOIN_MOTION_OUT not set", dir != null)
        // The shapes Yoin draws with (the rating seal's cookies, the Library tiles', the memory marks').
        val chain = listOf(
            "Cookie9Sided" to MaterialShapes.Cookie9Sided,
            "Cookie12Sided" to MaterialShapes.Cookie12Sided,
            "Clover4Leaf" to MaterialShapes.Clover4Leaf,
            "Sunny" to MaterialShapes.Sunny,
            "Gem" to MaterialShapes.Gem,
            "Bun" to MaterialShapes.Bun,
            "Ghostish" to MaterialShapes.Ghostish,
            "SoftBurst" to MaterialShapes.SoftBurst,
            "Cookie6Sided" to MaterialShapes.Cookie6Sided,
            "Heart" to MaterialShapes.Heart,
            "Circle" to MaterialShapes.Circle,
            "Cookie9Sided" to MaterialShapes.Cookie9Sided,
        )
        File(dir!!, "shapes.json").printWriter().use { json ->
            json.println("[")
            chain.zipWithNext().forEachIndexed { i, (a, b) ->
                val morph = Morph(a.second.normalized(), b.second.normalized())
                fun cubics(p: Float) = morph.asCubics(p).joinToString(",", "[", "]") { c ->
                    listOf(c.anchor0X, c.anchor0Y, c.control0X, c.control0Y, c.control1X, c.control1Y, c.anchor1X, c.anchor1Y)
                        .joinToString(",", "[", "]")
                }
                json.print("""{"from":"${a.first}","to":"${b.first}","start":${cubics(0f)},"end":${cubics(1f)}}""")
                json.println(if (i < chain.size - 2) "," else "")
            }
            json.println("]")
        }
    }

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xxxhdpi")
    @Test fun loader() {
        val root = out
        assumeTrue("YOIN_MOTION_OUT not set", root != null)
        val scheme = MotionStage.coverScheme(MotionSong.cover())
        MotionStage.useMillisecondFrames(rule)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MotionStage.TransparentWindow()
            YoinTheme(colorSchemeOverride = scheme) {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Box(Modifier.testTag(MotionStage.StageTag).padding(8.dp)) {
                            YoinLoadingIndicator(size = 240.dp)
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(500L, ignoreFrameDuration = true)
        val stage = MotionStage(rule, File(root!!, "loader_frames"))
        stage.frames(150)
        println("motion-book loader: ${stage.frames} frames")
    }
}
