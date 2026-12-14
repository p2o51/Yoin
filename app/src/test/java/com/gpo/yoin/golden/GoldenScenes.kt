package com.gpo.yoin.golden

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.roundToInt

/**
 * One golden of a component sheet: [content] on the theme's surface, [widthDp] wide, 16dp of margin.
 *
 * [textual]: it shows text, so it is also checked in Chinese (`*-zh`); a scene without text is checked in English
 * only. [settleMs]: how long the (paused) clock runs before the shot, enough for entry springs to land; endless
 * animations (the wave, the marquee, the aurora) are caught at that same moment every run.
 */
class GoldenScene(
    val name: String,
    val widthDp: Int = 360,
    val textual: Boolean = false,
    val settleMs: Long = 2_000L,
    val content: @Composable (zh: Boolean) -> Unit,
)

private const val SceneTag = "golden-scene"

/**
 * Draws each scene in turn, each in a fresh composition, and checks it as `<group>/<scene>-<theme>-<lang>.png`.
 * Every scene is checked before the test fails, so one run lists every golden that moved.
 *
 * The theme and the language come from the test's Robolectric qualifiers (`night`, `zh-rCN`), as in the app.
 */
fun ComposeContentTestRule.checkScenes(group: String, theme: String, lang: String, scenes: List<GoldenScene>) {
    val zh = lang == "zh"
    val shown = scenes.filter { !zh || it.textual }
    var current by mutableStateOf(shown.first())
    mainClock.autoAdvance = false
    setContent {
        YoinTheme {
            val scene = current
            key(scene.name) {
                // A Surface, as the app's screens are: the theme's surface colour and content colour.
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .testTag(SceneTag)
                        .width(scene.widthDp.dp),
                ) {
                    Box(modifier = Modifier.padding(16.dp)) { scene.content(zh) }
                }
            }
        }
    }
    val failures = mutableListOf<String>()
    shown.forEach { scene ->
        runOnUiThread {
            current = scene
            Snapshot.sendApplyNotifications()
        }
        // A frame for the new scene to compose, then its settle time.
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(scene.settleMs)
        // The window, cropped to the scene (a node's own captureToImage needs a real window under Robolectric).
        val bounds = onNodeWithTag(SceneTag).fetchSemanticsNode().boundsInRoot
        val window = rootBitmap()
        val bitmap = Bitmap.createBitmap(
            window,
            bounds.left.roundToInt(),
            bounds.top.roundToInt(),
            bounds.width.roundToInt().coerceAtMost(window.width - bounds.left.roundToInt()),
            bounds.height.roundToInt().coerceAtMost(window.height - bounds.top.roundToInt()),
        )
        try {
            Goldens.check(bitmap, "$group/${scene.name}-$theme-$lang")
        } catch (e: AssertionError) {
            failures += "${scene.name}-$theme-$lang: ${e.message?.lineSequence()?.firstOrNull()}"
        }
    }
    if (failures.isNotEmpty()) {
        throw AssertionError("${failures.size} golden(s) changed in $group:\n" + failures.joinToString("\n"))
    }
}
