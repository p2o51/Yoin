package com.gpo.yoin.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.currentState
import androidx.glance.state.PreferencesGlanceStateDefinition

/**
 * A widget's data version, in its Glance state: [reload] moves it, and a running session reads its data again.
 *
 * Glance's `update()` only recomposes a session that is still running (it lives on for a while after a tap or an
 * update), and `provideGlance` — where the data is read — runs once per session. So a pause tapped on Continue
 * playing, a pause from the notification or the app, or a new memory shortly after the last redraw would recompose
 * the data the session already had: the widget kept showing PAUSE (tablet test, 2026-11-30). Moving the version
 * first makes the session's [rememberWidgetData] load again; a new session reads fresh data anyway.
 */
internal val WidgetDataVersionKey = longPreferencesKey("widget_data_version")

/** Redraws [id] with freshly read data, whether or not its Glance session is still running. */
internal suspend fun GlanceAppWidget.reload(context: Context, id: GlanceId) {
    updateAppWidgetState(context, id) { prefs -> prefs[WidgetDataVersionKey] = (prefs[WidgetDataVersionKey] ?: 0L) + 1L }
    update(context, id)
}

/** [reload] for every placed instance of this widget. */
internal suspend fun GlanceAppWidget.reloadAll(context: Context) {
    GlanceAppWidgetManager(context).getGlanceIds(javaClass).forEach { id -> reload(context, id) }
}

/** The data version a session starts on ([rememberWidgetData]'s `startVersion`). */
internal suspend fun widgetDataVersion(context: Context, id: GlanceId): Long =
    runCatching { getAppWidgetState<Preferences>(context, PreferencesGlanceStateDefinition, id)[WidgetDataVersionKey] }
        .getOrNull() ?: 0L

/**
 * The data a session shows: [initial] (read in `provideGlance` at [startVersion]), then [load] again each time
 * [reload] moves the version while the session runs. A load that returns null keeps what is shown.
 */
@Composable
internal fun <T> rememberWidgetData(initial: T, startVersion: Long, load: suspend () -> T?): T {
    val version = currentState(WidgetDataVersionKey) ?: startVersion
    return produceState(initial, version) {
        if (version != startVersion) load()?.let { value = it }
    }.value
}
