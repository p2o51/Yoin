package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.nowplaying.focusink.focusTapOnControls
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * YOI-47: Focus's control area at phone widths — the transport keys keep 48 dp, and while the controls
 * show a tap on them or within 16 dp of them is theirs, never a lyric line's. Checks always; writes the
 * renders (the tap-priority band in red, the keys outlined) when YOIN_RENDER_OUT names a folder.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusControlsTapRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    // 1080 × 2400 @ 420
    @Config(qualifiers = "w411dp-h360dp-notnight")
    @Test fun phone() = render("focus-controls-411", prevToTopRow = 0f)

    @Config(qualifiers = "w411dp-h360dp-notnight")
    @Test fun phoneShortFocus() = render("focus-controls-411-short", prevToTopRow = 1f)

    // a Fold's cover screen, ~904 × 2316 @ 420
    @Config(qualifiers = "w344dp-h360dp-notnight")
    @Test fun foldCover() = render("focus-controls-344", prevToTopRow = 0f)

    @Config(qualifiers = "w344dp-h360dp-night")
    @Test fun foldCoverShortFocus() = render("focus-controls-344-short-dark", prevToTopRow = 1f)

    private fun render(name: String, prevToTopRow: Float) {
        var controls by mutableStateOf<Rect?>(null)
        var marginPx = 0f
        rule.setContent {
            YoinTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .drawWithContent {
                            drawContent()
                            marginPx = 16.dp.toPx()
                            val r = controls ?: return@drawWithContent
                            // the tap-priority band: the controls' rect grown by the margin
                            drawRect(
                                Color.Red.copy(alpha = 0.16f),
                                topLeft = Offset(r.left - marginPx, r.top - marginPx),
                                size = Size(r.width + 2 * marginPx, r.height + 2 * marginPx),
                            )
                            drawRect(
                                Color.Red,
                                topLeft = Offset(r.left - marginPx, r.top - marginPx),
                                size = Size(r.width + 2 * marginPx, r.height + 2 * marginPx),
                                style = Stroke(1.dp.toPx()),
                            )
                        },
                ) {
                    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                        Spacer(Modifier.height(24.dp))
                        // the last lyric lines over the controls (the ink lines' place in Focus)
                        Text("We let the lanterns go", style = MaterialTheme.typography.headlineSmall)
                        Text("over the harbor wall", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(12.dp))
                        PlaybackControls(
                            isPlaying = true,
                            onTogglePlayPause = {},
                            onSkipNext = {},
                            onSkipPrevious = {},
                            positionMs = 66_000L,
                            durationMs = 240_000L,
                            progress = 0.275f,
                            buffered = 0.5f,
                            onSeek = {},
                            playInteractionSource = remember { MutableInteractionSource() },
                            nextInteractionSource = remember { MutableInteractionSource() },
                            playPressed = false,
                            prevToTopRow = prevToTopRow,
                            live = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { controls = it.boundsInRoot() },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        // PLAY keeps 48 dp at least
        val play = rule.onNodeWithTag(TransportPlayTag).getBoundsInRoot()
        assertTrue("$name PLAY ${play.bottom - play.top}", play.bottom - play.top >= 48.dp)
        // the line just above the row is inside the controls' band; a line two rows up is not
        val r = controls!!
        marginPx = with(rule.density) { 16.dp.toPx() }
        assertTrue(focusTapOnControls(r.center.x, r.top - marginPx / 2f, r, shown = 1f, marginPx = marginPx))
        assertTrue(!focusTapOnControls(r.center.x, r.top - marginPx * 4f, r, shown = 1f, marginPx = marginPx))
        val dir = out ?: return
        dir.mkdirs()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
