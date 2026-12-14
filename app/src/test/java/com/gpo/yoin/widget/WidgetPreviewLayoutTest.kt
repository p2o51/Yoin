package com.gpo.yoin.widget

import android.content.Context
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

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
}
