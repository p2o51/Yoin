package com.gpo.yoin.desktop.player

import com.sun.jna.Pointer
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * [VlcBackend] on libVLC 3 through Yoin's own JNA binding ([LibVlc]): one `libvlc_media_player_t` of [vlc], which this
 * backend owns (both are freed by [release]).
 *
 * libVLC calls its event callback on its own threads, and nothing may call libVLC back from there (it would
 * deadlock), so the callback only hands the event to this backend's event thread, which tells the listener (as vlcj's
 * event thread did). The callback object is held in a field for as long as it is attached: JNA keeps only a weak
 * reference, and a collected callback called from C crashes the process.
 */
internal class JnaVlcBackend(private val vlc: LibVlcInstance) : VlcBackend {
    private val lib = vlc.lib
    private val player: Pointer = lib.libvlc_media_player_new(vlc.handle) ?: error("libvlc_media_player_new failed")
    private val events: Pointer? = lib.libvlc_media_player_event_manager(player)
    @Volatile private var listener: ((VlcBackend.Event) -> Unit)? = null
    private var released = false

    private val eventThread: ExecutorService =
        Executors.newSingleThreadExecutor { r -> Thread(r, "yoin-vlc-events").apply { isDaemon = true } }

    private val callback = LibVlc.EventCallback { event, _ ->
        val type = event?.getInt(0) ?: return@EventCallback
        val mapped = EVENTS[type] ?: return@EventCallback
        if (!eventThread.isShutdown) runCatching { eventThread.execute { send(mapped) } }
    }

    init {
        events?.let { em -> EVENTS.keys.forEach { lib.libvlc_event_attach(em, it, callback, null) } }
    }

    private fun send(event: VlcBackend.Event) {
        try {
            listener?.invoke(event)
        } catch (t: Throwable) {
            System.err.println("[VlcPlayer] event handler failed: $t")
        }
    }

    override fun setListener(listener: ((VlcBackend.Event) -> Unit)?) {
        this.listener = listener
    }

    override fun load(mrl: String, startMs: Long, play: Boolean) {
        val media = if (isLocation(mrl)) lib.libvlc_media_new_location(vlc.handle, mrl) else lib.libvlc_media_new_path(vlc.handle, mrl)
        if (media == null) {
            // libVLC couldn't even make a media of it: the same as failing to open it.
            eventThread.execute { send(VlcBackend.Event.ERROR) }
            return
        }
        if (startMs > 0) lib.libvlc_media_add_option(media, String.format(Locale.ROOT, ":start-time=%.3f", startMs / 1000.0))
        lib.libvlc_media_player_set_media(player, media)
        // The player holds its own reference to the media.
        lib.libvlc_media_release(media)
        if (play) lib.libvlc_media_player_play(player)
    }

    override fun play() {
        lib.libvlc_media_player_play(player)
    }

    override fun pause() = lib.libvlc_media_player_set_pause(player, 1)
    override fun stop() = lib.libvlc_media_player_stop(player)
    override fun seek(positionMs: Long) = lib.libvlc_media_player_set_time(player, positionMs)

    override fun setVolume(percent: Int) {
        lib.libvlc_audio_set_volume(player, percent)
    }

    override fun timeMs(): Long = lib.libvlc_media_player_get_time(player)
    override fun lengthMs(): Long = lib.libvlc_media_player_get_length(player)

    override fun release() {
        if (released) return
        released = true
        listener = null
        events?.let { em -> EVENTS.keys.forEach { lib.libvlc_event_detach(em, it, callback, null) } }
        lib.libvlc_media_player_release(player)
        vlc.release()
        eventThread.shutdown()
    }

    companion object {
        private val EVENTS = mapOf(
            LibVlc.MediaPlayerPlaying to VlcBackend.Event.PLAYING,
            LibVlc.MediaPlayerPaused to VlcBackend.Event.PAUSED,
            LibVlc.MediaPlayerEndReached to VlcBackend.Event.FINISHED,
            LibVlc.MediaPlayerEncounteredError to VlcBackend.Event.ERROR,
        )

        /** A URL-like MRL (`scheme://…`, the scheme two letters or more so `C:\…` stays a path) opens as a location. */
        private val LOCATION = Regex("^[A-Za-z][A-Za-z0-9+.\\-]+://")

        fun isLocation(mrl: String): Boolean = LOCATION.containsMatchIn(mrl)
    }
}
