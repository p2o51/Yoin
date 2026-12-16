package com.gpo.yoin.desktop.player.sing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.sing.SingGainCurve
import com.gpo.yoin.shared.sing.SingLiveMixCore
import com.gpo.yoin.shared.sing.SingRampCurve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Whether the playing song can be sung, before anyone asks. */
sealed interface SingAvailability {
    data object Available : SingAvailability

    data class Unavailable(val reason: SingUnavailableReason) : SingAvailability
}

/** Android's reasons, as the desktop has them (no device gate: every Apple silicon Mac runs the model far faster than the song). */
enum class SingUnavailableReason {
    /** Apple Music and Spotify play in their own players; their audio never reaches Yoin's tap. */
    ProviderUnsupported,

    /** Nothing to read the song from (nothing playing, no stream URL). */
    NoSource,

    /** A DLNA speaker plays the song: it fetches the stream itself, so this Mac's vocal removal can't reach it. */
    OnSpeaker,
}

/** What a Sing UI shows: off, getting the vocal ready, singing, or why not. */
sealed interface SingMode {
    data object Off : SingMode

    data class Preparing(val progress: Float?) : SingMode

    data object Ready : SingMode

    /** On, but this song can't be sung (it plays as it is); the next song may. */
    data class Unavailable(val reason: SingUnavailableReason) : SingMode
}

/** The vocal slider: [position] 0..1 drives [gain] through [SingGainCurve] (Android's VocalLevel). */
data class VocalLevel(val position: Float) {
    val gain: Float get() = SingGainCurve.gainFor(position)
    val percent: Int get() = Math.round(gain * 100f)

    companion object {
        val DEFAULT = VocalLevel(SingGainCurve.DEFAULT_POSITION)
    }
}

/**
 * The API the desktop's Sing UI binds to (Android's SingController, live mode): [availability] of the playing song,
 * [enter] / [exit] / [toggle], [mode], [level] + [setVocalLevel] (snapping to the 12 % default, [SingGainCurve.snap]).
 * Compose state, so the lyric tools and the menu bar follow it.
 *
 * On: the AV engine's items carry the live tap ([SingNative.setArmed]) and the gain glides from the mix down to the
 * level over 950 ms (ease-out cubic) once V is there — again on every new song Sing follows. Off: the vocal comes back
 * over 750 ms (ease-in-out), then the tap is unbound and the items are made without it. Only Navidrome / Subsonic songs
 * the AV engine plays can be sung; with Sing on, an Apple Music song plays as it is and the next Subsonic one is sung.
 */
class DesktopSingController(
    private val scope: CoroutineScope,
    private val engine: DesktopSingEngine,
    private val native: SingNative,
    private val playback: StateFlow<DesktopPlaybackState>,
    /** The song the AV engine plays and the URL it was given ([com.gpo.yoin.desktop.player.MacDesktopPlayer.currentAvItem]). */
    private val avItem: () -> Pair<DesktopTrack, String>?,
    /** Monotonic ms, as [DesktopPlaybackState.positionSampledAtMs]. */
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    /** A DLNA speaker plays now ([com.gpo.yoin.desktop.player.RoutingDesktopPlayer.onDlna]). */
    private val onSpeaker: () -> Boolean = { false },
) {
    var enabled by mutableStateOf(false)
        private set
    var level by mutableStateOf(VocalLevel.DEFAULT)
        private set
    var mode by mutableStateOf<SingMode>(SingMode.Off)
        private set
    var availability by mutableStateOf<SingAvailability>(SingAvailability.Unavailable(SingUnavailableReason.NoSource))
        private set

    /** Bumped when Sing failed and turned itself off (the key's brief cue); [lastFailure] says why. */
    var failureTick by mutableIntStateOf(0)
        private set
    var lastFailure: SingFailure? = null
        private set

    /** Called on a failure (the app shows a message). */
    @Volatile var onFailure: (SingFailure) -> Unit = {}

    /** The request Sing works on now (null: none). */
    private var serving: SingRequest? = null
    private var exitJob: Job? = null
    private var ticker: Job? = null

    init {
        scope.launch { playback.collect { onPlayback(it) } }
        scope.launch { engine.status.collect { onStatus(it) } }
    }

    /** Whether the Sing key shows (Android: a Subsonic song that can be sung, or Sing already on). */
    val keyVisible: Boolean get() = enabled || availability is SingAvailability.Available

    fun toggle() {
        if (enabled) exit() else enter()
    }

    /** Sing on for the playing song. False when there is none or it can't be sung. */
    @Synchronized
    fun enter(): Boolean {
        if (enabled) return true
        val request = requestFor(playback.value) ?: return false
        exitJob?.cancel()
        enabled = true
        native.setArmed(true)
        follow(request)
        ticker = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                report(playback.value)
            }
        }
        return true
    }

    @Synchronized
    fun exit() {
        if (!enabled) return
        enabled = false
        mode = SingMode.Off
        ticker?.cancel()
        ticker = null
        serving = null
        engine.cancel()
        native.setLevel(1f, SingLiveMixCore.CUT_OUT_GLIDE_MS, SingRampCurve.EaseInOut)
        // Exiting at the top (a drag past 100 %) resets the remembered level to the default, as on Android.
        if (level.position >= MAX_RESET_THRESHOLD) level = VocalLevel.DEFAULT
        exitJob = scope.launch {
            delay(SingLiveMixCore.CUT_OUT_GLIDE_MS + 100L)
            synchronized(this@DesktopSingController) {
                if (!enabled) {
                    native.unbind()
                    native.setArmed(false)
                }
            }
        }
        availability = availabilityOf(playback.value)
    }

    /** Moves the vocal slider ([position] 0..1), snapping to the default 12 % when close to it. */
    fun setVocalLevel(position: Float) {
        level = VocalLevel(SingGainCurve.snap(position.coerceIn(0f, 1f)))
        if (enabled) native.setLevel(level.gain, SingLiveMixCore.SLIDER_RAMP_MS, SingRampCurve.Linear)
    }

    /**
     * One step of the level, up (+1) or down (-1): VoiceOver's increment / decrement and the capsule's ↑ / ↓. A step that
     * the snap to 12 % would undo goes on to the next one, so stepping always gets past the default.
     */
    fun stepVocalLevel(direction: Int) {
        val from = level.position
        var to = from
        var steps = 1
        while (to == from && steps <= 1f / LEVEL_STEP) {
            to = SingGainCurve.snap((from + direction * LEVEL_STEP * steps).coerceIn(0f, 1f))
            steps++
        }
        setVocalLevel(to)
    }

    /** Settings › Playback › Sing cache: what's kept, and Clear. */
    fun cacheBytes(): Long = engine.cache.sizeBytes()

    fun clearCache() = engine.cache.clear()

    @Synchronized
    private fun onPlayback(state: DesktopPlaybackState) {
        availability = availabilityOf(state)
        if (enabled) report(state)
    }

    /** Sing follows the playing song: a new one starts (gliding in from the mix), the same one hears where the listener is. */
    @Synchronized
    private fun report(state: DesktopPlaybackState) {
        if (!enabled) return
        val request = requestFor(state)
        if (request == null) {
            if (serving != null) {
                serving = null
                engine.cancel()
                native.unbind()
            }
            val reason = (availabilityOf(state) as? SingAvailability.Unavailable)?.reason ?: SingUnavailableReason.NoSource
            mode = SingMode.Unavailable(reason)
            return
        }
        val current = serving
        if (current == null || current.key != request.key || current.item != request.item) {
            follow(request)
        } else {
            engine.onPlayhead(request.positionMs, request.playing)
        }
    }

    private fun follow(request: SingRequest) {
        serving = request
        mode = SingMode.Preparing(null)
        // The new song plays as it is until V is there, then glides in from the mix.
        native.setLevel(level.gain, SingLiveMixCore.CUT_IN_GLIDE_MS, SingRampCurve.EaseOutCubic, cutIn = true)
        engine.start(request)
    }

    @Synchronized
    private fun onStatus(status: Pair<String, SingStatus>?) {
        val (key, s) = status ?: return
        if (!enabled || serving?.key != key) return
        when (s) {
            is SingStatus.Preparing -> mode = SingMode.Preparing(s.progress)
            SingStatus.Ready -> mode = SingMode.Ready
            is SingStatus.Failed -> {
                // Off cleanly, so the next songs don't fail in turn and a click tries again.
                lastFailure = s.reason
                exit()
                failureTick++
                onFailure(s.reason)
            }
        }
    }

    private fun availabilityOf(state: DesktopPlaybackState): SingAvailability {
        val track = state.queue.getOrNull(state.index) ?: return SingAvailability.Unavailable(SingUnavailableReason.NoSource)
        if (track.source != DesktopSource.SUBSONIC) return SingAvailability.Unavailable(SingUnavailableReason.ProviderUnsupported)
        if (onSpeaker()) return SingAvailability.Unavailable(SingUnavailableReason.OnSpeaker)
        if (track.streamUrl.isNullOrBlank()) return SingAvailability.Unavailable(SingUnavailableReason.NoSource)
        return SingAvailability.Available
    }

    /** The playing song as Sing asks for it, when the AV engine plays it. */
    private fun requestFor(state: DesktopPlaybackState): SingRequest? {
        if (availabilityOf(state) != SingAvailability.Available) return null
        val track = state.queue.getOrNull(state.index) ?: return null
        val (playing, item) = avItem() ?: return null
        if (playing.id != track.id) return null
        val position = if (state.isPlaying) state.positionMs + (clock() - state.positionSampledAtMs).coerceAtLeast(0L) else state.positionMs
        return SingRequest(
            key = SingSongKeys.keyFor(item, track),
            item = item,
            suffix = SingSongKeys.suffixOf(item, track),
            positionMs = position.coerceAtLeast(0L),
            playing = state.isPlaying,
        )
    }

    companion object {
        /** Exiting at or above this position (the drag past the top) resets the level to the default. */
        const val MAX_RESET_THRESHOLD = 0.995f

        /** How often the playhead goes to the engine while Sing is on (and on every change of the player's state). */
        const val TICK_MS = 500L

        /** A step of the level ([stepVocalLevel]), of the capsule's travel. */
        const val LEVEL_STEP = 0.05f
    }
}
