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
 * after the widgets' data changed ([WidgetRefresher]). Android 12–14 use the static `previewLayout`, older ones
 * `previewImage` (res/xml/widget_*_info.xml).
 */
internal object WidgetPreviews {
    private const val PREFS = "widget_previews"
    private const val KEY_LAST = "last_published"
    private const val MIN_INTERVAL_MS = 60 * 60 * 1000L
    private const val TAG = "WidgetPreviews"

    suspend fun publish(context: Context, now: Long = System.currentTimeMillis()) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!due(prefs.getLong(KEY_LAST, 0L), now)) return
        runCatching {
            val manager = GlanceAppWidgetManager(context)
            val play = manager.setWidgetPreviews(PlayWidgetReceiver::class)
            val memory = manager.setWidgetPreviews(MemoryWidgetReceiver::class)
            // Inbox draws no data; its generated preview only needs publishing once in a while like the others.
            val inbox = manager.setWidgetPreviews(InboxWidgetReceiver::class)
            // A rate-limited answer leaves the stamp alone: the next data change tries again.
            if (play == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS ||
                memory == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS ||
                inbox == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
            ) {
                prefs.edit { putLong(KEY_LAST, now) }
            }
        }.onFailure { Log.w(TAG, "Widget previews not published", it) }
    }

    /** At most once per [MIN_INTERVAL_MS]; a clock that went back counts as due. */
    internal fun due(last: Long, now: Long): Boolean = last <= 0L || now < last || now - last >= MIN_INTERVAL_MS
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
