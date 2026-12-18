package com.gpo.yoin.widget

import android.content.Context
import android.graphics.Bitmap
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * The picker's static previews (`previewLayout`) are inflated as RemoteViews: only @RemoteView classes may be in
 * them (a plain View makes the launcher show "Couldn't add widget"). Android 15+ falls back to them until the app
 * has published a generated preview, e.g. right after install.
 */
@RunWith(RobolectricTestRunner::class)
class WidgetPreviewLayoutTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun applies(layout: Int) {
        RemoteViews(context.packageName, layout).apply(context, FrameLayout(context))
    }

    @Test
    fun should_inflateAsRemoteViews_when_thePickerShowsMemoriesStaticPreview() = applies(R.layout.widget_preview_memories)

    @Test
    fun should_inflateAsRemoteViews_when_thePickerShowsContinuePlayingStaticPreview() =
        applies(R.layout.widget_preview_continue_playing)

    @Test
    fun should_inflateAsRemoteViews_when_thePickerShowsInboxStaticPreview() = applies(R.layout.widget_preview_inbox)

    /**
     * The system keeps a generated preview with its bitmaps re-encoded as lossless WebP, which an ALPHA_8 mask can't
     * be (YOI-135: the Bun backing vanished from the picker). A preview's masks are ARGB_8888 with their alpha kept;
     * a placed widget's stay ALPHA_8.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun should_keepMasksEncodable_when_drawnForAGeneratedPreview() {
        val mask = { stretchedShapeMask(WidgetShapes.Bun, 120, 40) }
        val placed = mask()
        assertSame(placed, WidgetBitmaps(context).of("bun") { placed })
        val preview = WidgetBitmaps(context, preview = true).of("bun") { mask() }
        assertEquals(Bitmap.Config.ARGB_8888, preview.config)
        assertTrue(preview.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, ByteArrayOutputStream()))
        // Same shape: the alpha follows the mask, the colour is white (a tint colours it).
        for ((x, y) in listOf(60 to 20, 0 to 0, 119 to 39, 30 to 5)) {
            assertEquals("alpha at $x,$y", placed.getPixel(x, y) ushr 24, preview.getPixel(x, y) ushr 24)
        }
        assertEquals(0xFFFFFF, preview.getPixel(60, 20) and 0xFFFFFF)
    }
}
