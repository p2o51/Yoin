package com.gpo.yoin.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidgetManager
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.ConnectionPhase
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * What Continue playing shows while something is loaded in the player: the song, playing or paused. Only the moments
 * the widget changes on — a song change, play / pause, the player going away — make a new one ([of] keeps no
 * position), so the widget is never redrawn per progress tick.
 */
internal data class WidgetLiveTrack(
    val track: Track,
    val playing: Boolean,
    val activityContext: ActivityContext,
) {
    val provider: String get() = track.id.provider

    /**
     * The player can be driven from the widget without a host Activity: Media3 / MusicKit are reached through the
     * media session. Spotify's App Remote needs a started Yoin Activity, so Spotify goes through the invisible
     * [WidgetPlayActivity].
     */
    val controllableInBackground: Boolean get() = provider != MediaId.PROVIDER_SPOTIFY

    companion object {
        fun of(state: PlaybackState, context: ActivityContext): WidgetLiveTrack? {
            if (state.connectionPhase != ConnectionPhase.Ready) return null
            val track = state.currentTrack ?: return null
            return WidgetLiveTrack(track, playing = state.playWhenReady, activityContext = context)
        }
    }
}

/**
 * Continue playing's link to the player, attached once the app builds its [PlaybackManager] (never built just for the
 * widget). It keeps [live] for the widget to read, writes the [WidgetResumePoint] where the user stops (a pause
 * keeps the exact spot; a new song its start) and re-renders the placed Continue playing widgets — only on those
 * moments.
 */
internal object WidgetNowPlaying {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, error ->
            Log.w(TAG, "Continue playing follower stopped", error)
        },
    )
    private var job: Job? = null

    @Volatile
    var live: WidgetLiveTrack? = null
        private set

    @Volatile
    private var manager: PlaybackManager? = null

    /** The player of this process, when the app has built one. */
    val playback: PlaybackManager? get() = manager

    @OptIn(FlowPreview::class)
    fun attach(context: Context, playback: PlaybackManager, profileId: () -> String?) {
        val app = context.applicationContext
        manager = playback
        job?.cancel()
        job = scope.launch {
            val store = WidgetResumeStore(app)
            val moments = combine(playback.playbackState, playback.currentActivityContext) { state, activity ->
                WidgetLiveTrack.of(state, activity) to state
            }
                .distinctUntilChanged { a, b ->
                    a.first?.track?.id == b.first?.track?.id &&
                        a.first?.playing == b.first?.playing &&
                        a.first?.activityContext == b.first?.activityContext
                }
            launch {
                moments.collect { (now, state) ->
                    live = now
                    // Where the user stopped: the song that was playing, at the player's own position.
                    val track = now?.track ?: return@collect
                    val profile = profileId() ?: return@collect
                    val position = playback.livePositionMs()
                    store.write(
                        WidgetResumePoint.of(
                            profileId = profile,
                            track = track,
                            trackIndex = state.currentIndex,
                            positionMs = position,
                            durationMs = state.duration,
                            activityContext = now.activityContext,
                            now = System.currentTimeMillis(),
                        ),
                    )
                }
            }
            // Re-render only when what the widget shows changes; the first value is what it already shows.
            moments
                .map { it.first }
                .distinctUntilChanged()
                .drop(1)
                .debounce(REFRESH_DEBOUNCE_MS)
                .collect { refreshContinuePlaying(app) }
        }
    }

    private suspend fun refreshContinuePlaying(context: Context) {
        runSuspendCatching {
            val manager = GlanceAppWidgetManager(context)
            val ids = manager.getGlanceIds(PlayWidget::class.java)
            ids.forEach { PlayWidget().reload(context, it) }
        }.onFailure { Log.w(TAG, "Continue playing refresh failed", it) }
    }

    private const val TAG = "WidgetNowPlaying"

    /** Play → pause → play in quick taps lands as one redraw. */
    private const val REFRESH_DEBOUNCE_MS = 400L
}
