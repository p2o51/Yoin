package com.gpo.yoin.ui.navigation.back

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.gpo.yoin.ui.theme.YoinMotion
import kotlinx.coroutines.CancellationException

/**
 * Back over the add panel (Inbox v3): the panel shrinks toward its button with the finger ([onProgress], eased as the
 * system's own previews are), the release finishes it ([onBack]) and a cancelled gesture lets it grow back ([onCancel]).
 * Composed only while the panel is open, after the page under it, so it is the one that hears back. An empty flow
 * (3-button back, a hardware key) goes straight to [onBack].
 */
@Composable
internal fun AddPanelPredictiveBack(enabled: Boolean, onProgress: suspend (Float) -> Unit, onBack: () -> Unit, onCancel: () -> Unit) {
    val progressNow by rememberUpdatedState(onProgress)
    val backNow by rememberUpdatedState(onBack)
    val cancelNow by rememberUpdatedState(onCancel)
    PredictiveBackHandler(enabled = enabled) { events ->
        try {
            events.collect { event -> progressNow(YoinMotion.backGestureEasing.transform(event.progress.coerceIn(0f, 1f))) }
            backNow()
        } catch (e: CancellationException) {
            cancelNow()
            throw e
        }
    }
}
