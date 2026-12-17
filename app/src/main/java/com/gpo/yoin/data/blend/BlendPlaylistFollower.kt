package com.gpo.yoin.data.blend

import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.gpo.yoin.AppContainer
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Keeps followed Blend playlist blocks fresh without background jobs or alarms: on each app
 * foreground (`ProcessLifecycleOwner` `onStart`), once startup completes and after [START_DELAY_MS],
 * refreshes playlist blocks past the 6-hour cooldown ([BlendRepository.FOLLOW_INTERVAL_MS]) on
 * [Dispatchers.IO].
 */
internal object BlendPlaylistFollower {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error ->
            Log.w(TAG, "Blend playlist follow-up stopped", error)
        },
    )
    private var job: Job? = null

    fun start(container: AppContainer) {
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    if (job?.isActive == true) return
                    job = scope.launch {
                        container.profileStartupDone.first { it }
                        if (!container.blendLabsStore.isEnabled) return@launch
                        delay(START_DELAY_MS)
                        val summary = container.blendRepository.followDue()
                        if (summary.checked > 0) Log.i(TAG, "Followed Blend playlists: $summary")
                    }
                }
            },
        )
    }

    private const val TAG = "BlendPlaylistFollower"
    private const val START_DELAY_MS = 8_000L
}
