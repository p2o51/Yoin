package com.gpo.yoin.desktop.player

import com.gpo.yoin.desktop.mac.YoinMac
import com.gpo.yoin.desktop.mac.YoinMacLib
import com.gpo.yoin.desktop.mac.takeString

/** [MacPlayerNative] over libYoinMacPlayer.dylib. Events arrive on the AppKit main thread. */
class JnaMacPlayerNative(private val lib: YoinMacLib) : MacPlayerNative {
    @Volatile private var listener: ((MacPlayerEvent) -> Unit)? = null

    // Held in a field: JNA only keeps a weak reference to callbacks.
    private val callback = YoinMacLib.EventCallback { kind, payload ->
        try {
            MacPlayerEvent.parse(kind, payload)?.let { listener?.invoke(it) }
        } catch (t: Throwable) {
            System.err.println("[MacPlayer] event handler failed: $t")
        }
    }

    init {
        lib.yoin_player_set_event_callback(callback)
    }

    override fun setListener(listener: ((MacPlayerEvent) -> Unit)?) {
        this.listener = listener
    }

    override fun setQueue(engine: MacEngine, generation: Long, items: List<String>, start: Int, positionMs: Long, autoplay: Boolean) {
        lib.yoin_player_set_queue(engine.id, generation, items.joinToString("\n"), start, positionMs, if (autoplay) 1 else 0)
    }

    override fun play(engine: MacEngine) = lib.yoin_player_play(engine.id)
    override fun pause(engine: MacEngine) = lib.yoin_player_pause(engine.id)
    override fun stop(engine: MacEngine) = lib.yoin_player_stop(engine.id)
    override fun skipTo(engine: MacEngine, index: Int) = lib.yoin_player_skip_to(engine.id, index)
    override fun seek(engine: MacEngine, positionMs: Long) = lib.yoin_player_seek(engine.id, positionMs)
    override fun setVolume(engine: MacEngine, volume: Float) = lib.yoin_player_set_volume(engine.id, volume)
    override fun endAfterCurrent(engine: MacEngine) = lib.yoin_player_end_after_current(engine.id)
    override fun insert(engine: MacEngine, index: Int, items: List<String>) =
        lib.yoin_player_insert(engine.id, index, items.joinToString("\n"))
    override fun remove(engine: MacEngine, index: Int, count: Int) = lib.yoin_player_remove(engine.id, index, count)
    override fun move(engine: MacEngine, from: Int, to: Int) = lib.yoin_player_move(engine.id, from, to)
    override fun replaceAfter(engine: MacEngine, index: Int, items: List<String>) =
        lib.yoin_player_replace_after(engine.id, index, items.joinToString("\n"))
    override fun setRepeatOne(engine: MacEngine, on: Boolean) = lib.yoin_player_set_repeat_one(engine.id, if (on) 1 else 0)

    override fun setGains(gains: Map<String, Float>) =
        lib.yoin_player_set_gains(gains.entries.joinToString("\n") { (id, v) -> "$id\t$v" })

    override fun setNowPlaying(info: NowPlayingInfo) = lib.yoin_nowplaying_set(
        info.title, info.artist, info.album, info.artworkUrl,
        info.durationMs ?: -1, info.positionMs, if (info.playing) 1 else 0,
    )

    override fun updateNowPlaying(positionMs: Long, durationMs: Long?, playing: Boolean) =
        lib.yoin_nowplaying_update(positionMs, durationMs ?: -1, if (playing) 1 else 0)

    override fun clearNowPlaying() = lib.yoin_nowplaying_clear()

    override fun setRemoteCommandsEnabled(enabled: Boolean) = lib.yoin_remote_set_enabled(if (enabled) 1 else 0)

    /** Debug: what MPNowPlayingInfoCenter holds right now. Blocks; not on the main thread. */
    fun describeNowPlaying(): String? = lib.takeString(lib.yoin_nowplaying_describe(5))

    companion object {
        /** null when libYoinMacPlayer.dylib is not available (not a Mac, or not built). */
        fun loadOrNull(): JnaMacPlayerNative? = YoinMac.lib?.let(::JnaMacPlayerNative)
    }
}
