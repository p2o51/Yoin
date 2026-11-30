package com.gpo.yoin.widget

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.gpo.yoin.data.model.MediaId
import kotlinx.coroutines.launch

/**
 * The widget's play button lands here: an invisible Activity, so playback starts from a foreground context
 * (no background foreground-service start) and Spotify's App Remote — which only connects while a Yoin
 * Activity is started — has a host. It finishes once the requested track is actually playing; a failure or a
 * timeout opens the detail page. Artists have no single queue to resume, so they open the artist page instead.
 */
class WidgetPlayActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val entity = intent.getStringExtra(WidgetIntents.EXTRA_ENTITY)?.let { runCatching { WidgetEntity.valueOf(it) }.getOrNull() }
        val id = MediaId.parseOrNull(intent.getStringExtra(WidgetIntents.EXTRA_ID))
        if (entity == null || id == null) {
            finishQuietly()
            return
        }
        if (entity == WidgetEntity.ARTIST) {
            startActivity(WidgetIntents.openDetail(this, entity, id))
            finishQuietly()
            return
        }
        lifecycleScope.launch {
            val started = startPlayback(entity, id)
            if (!started) startActivity(WidgetIntents.openDetail(this@WidgetPlayActivity, entity, id))
            finishQuietly()
        }
    }

    private suspend fun startPlayback(entity: WidgetEntity, id: MediaId): Boolean = EntityPlayback.start(
        container = yoinContainer,
        entity = entity,
        id = id,
        title = intent.getStringExtra(EXTRA_TITLE).orEmpty(),
        subtitle = intent.getStringExtra(EXTRA_SUBTITLE),
    )

    private fun finishQuietly() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        const val EXTRA_TITLE = "widget_title"
        const val EXTRA_SUBTITLE = "widget_subtitle"
    }
}
