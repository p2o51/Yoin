package com.gpo.yoin.widget

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import androidx.glance.appwidget.GlanceAppWidgetManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The widget picker's previews (decision 5 of the 2026-11 widgets proposal). Android 15+ shows a generated preview
 * drawn from the user's own data ([PlayWidget.providePreview] / [MemoryWidget.providePreview]), pushed with
 * `setWidgetPreviews`; the system rate-limits that call, so it runs at most once per [MIN_INTERVAL_MS] and only
 * after the widgets' data changed ([WidgetRefresher]) — or at once when what the previews were drawn with changed
 * ([signature]): the system keeps the last preview published, drawn in the app's language and theme of the moment,
 * until the app publishes another. Android 12–14 use the static `previewLayout`, or `previewImage` in a
 * launcher that can't draw one (res/xml/widget_*_info.xml).
 */
internal object WidgetPreviews {
    private const val PREFS = "widget_previews"
    private const val KEY_LAST = "last_published"
    private const val KEY_SIGNATURE = "signature"
    private const val MIN_INTERVAL_MS = 60 * 60 * 1000L
    private const val TAG = "WidgetPreviews"

    /** Bump when the previews' drawing changes, so an update replaces the previews the system kept (YOI-135: 2). */
    private const val PREVIEW_VERSION = 2

    suspend fun publish(context: Context, now: Long = System.currentTimeMillis()) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val signature = signature(context.resources.configuration)
        if (!due(prefs.getLong(KEY_LAST, 0L), now, changed = prefs.getString(KEY_SIGNATURE, null) != signature)) return
        runCatching {
            val manager = GlanceAppWidgetManager(context)
            val results = listOf(
                manager.setWidgetPreviews(PlayWidgetReceiver::class),
                manager.setWidgetPreviews(MemoryWidgetReceiver::class),
                // Inbox draws no data; its generated preview only needs publishing once in a while like the others.
                manager.setWidgetPreviews(InboxWidgetReceiver::class),
            )
            // A rate-limited answer leaves the stamp alone: the next data change tries again. The signature is
            // kept only once every preview took it, so one the system turned away is tried again too.
            val published = results.map { it == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS }
            if (published.any { it }) {
                prefs.edit {
                    putLong(KEY_LAST, now)
                    if (published.all { it }) putString(KEY_SIGNATURE, signature)
                }
            }
        }.onFailure { Log.w(TAG, "Widget previews not published", it) }
    }

    /**
     * At most once per [MIN_INTERVAL_MS]; a clock that went back counts as due, and so does a [changed] signature
     * (another drawing, language or light / dark: the previews show words and a theme-drawn score emblem).
     */
    internal fun due(last: Long, now: Long, changed: Boolean = false): Boolean =
        changed || last <= 0L || now < last || now - last >= MIN_INTERVAL_MS

    /** What the published previews depend on besides the data: their drawing, the language and light / dark. */
    internal fun signature(configuration: Configuration): String {
        val night = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return "$PREVIEW_VERSION|${configuration.locales.toLanguageTags()}|$night"
    }
}

/**
 * The Memories widget's score emblem is a bitmap drawn for the theme of the moment (its colours differ in dark):
 * while Yoin's process lives, a light ⇄ dark switch redraws the placed Memories widgets. The system's own update
 * period covers a switch while the process is gone.
 */
internal object WidgetThemeFollower {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var registered = false

    fun register(context: Context) {
        if (registered) return
        registered = true
        val application = context.applicationContext
        application.registerComponentCallbacks(Callbacks(application))
    }

    private class Callbacks(private val app: Context) : ComponentCallbacks {
        private var night = app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK

        override fun onConfigurationChanged(newConfig: Configuration) {
            val now = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK
            if (now == night) return
            night = now
            scope.launch {
                runCatching {
                    if (GlanceAppWidgetManager(app).getGlanceIds(MemoryWidget::class.java).isNotEmpty()) {
                        MemoryWidget().reloadAll(app)
                    }
                }
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = Unit
    }
}
