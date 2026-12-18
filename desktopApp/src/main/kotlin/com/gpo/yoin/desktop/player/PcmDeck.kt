package com.gpo.yoin.desktop.player

import com.sun.jna.Pointer
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * One decoder of the gapless prototype ([GaplessVlcBackend]): a libVLC media player whose decoded audio comes back to
 * Yoin as PCM ([Sink]) instead of going to a sound card. [JnaPcmDeck] in the app, a fake in tests.
 */
interface PcmDeck {
    /** What the deck reports; every call may come on any thread but never while the deck is being called. */
    interface Sink {
        /** The PCM that follows is in [format] (S16N, at most 2 channels). */
        fun format(format: PcmFormat)
        fun pcm(data: ByteArray)

        /** libVLC dropped what it had decoded (a seek): what came before is stale. */
        fun flushed()

        /** No more samples for this media (libVLC drains its output at the end of the stream). */
        fun drained()
        fun event(event: VlcBackend.Event)
    }

    fun setSink(sink: Sink?)
    fun load(mrl: String, startMs: Long, play: Boolean)
    fun play()
    fun pause()
    fun stop()
    fun seek(positionMs: Long)
    fun timeMs(): Long
    fun lengthMs(): Long
    fun release()
}

/**
 * [PcmDeck] on one `libvlc_media_player_t` of [vlc] with libVLC's audio callbacks (the amem output, LGPL-2.1+ like the
 * rest): libVLC decodes, resamples nothing (the song's own rate), downmixes to stereo at most and converts to S16N.
 * libVLC hands the samples over about 2 s ahead of when it would play them (AOUT_MAX_PREPARE_TIME) and drops any it
 * thinks are late, so the callbacks never block: they copy and return.
 *
 * As in [JnaVlcBackend], the callbacks are held in fields (JNA keeps only weak references) and events are handed off
 * libVLC's thread to this deck's own.
 */
internal class JnaPcmDeck(private val vlc: LibVlcInstance, name: String) : PcmDeck {
    private val lib = vlc.lib
    private val player: Pointer = lib.libvlc_media_player_new(vlc.handle) ?: error("libvlc_media_player_new failed")
    private val events: Pointer? = lib.libvlc_media_player_event_manager(player)
    @Volatile private var sink: PcmDeck.Sink? = null
    @Volatile private var frameBytes = 4
    private var released = false

    private val eventThread: ExecutorService =
        Executors.newSingleThreadExecutor { r -> Thread(r, "yoin-vlc-$name-events").apply { isDaemon = true } }

    private val onEvent = LibVlc.EventCallback { event, _ ->
        val type = event?.getInt(0) ?: return@EventCallback
        val mapped = EVENTS[type] ?: return@EventCallback
        if (!eventThread.isShutdown) runCatching { eventThread.execute { sink?.event(mapped) } }
    }

    private val onSetup = LibVlc.AudioSetupCallback { _, format, rate, channels ->
        if (format == null || rate == null || channels == null) return@AudioSetupCallback -1
        format.write(0, "S16N".toByteArray(Charsets.US_ASCII), 0, 4)
        val ch = channels.getInt(0).coerceIn(1, 2)
        channels.setInt(0, ch)
        frameBytes = ch * 2
        sink?.format(PcmFormat(rate.getInt(0), ch))
        0
    }

    private val onPlay = LibVlc.AudioPlayCallback { _, samples, count, _ ->
        if (samples != null && count > 0) sink?.pcm(samples.getByteArray(0, count * frameBytes))
    }

    private val onFlush = LibVlc.AudioTimeCallback { _, _ -> sink?.flushed() }
    private val onDrain = LibVlc.AudioDrainCallback { sink?.drained() }

    init {
        lib.libvlc_audio_set_callbacks(player, onPlay, null, null, onFlush, onDrain, null)
        lib.libvlc_audio_set_format_callbacks(player, onSetup, null)
        events?.let { em -> EVENTS.keys.forEach { lib.libvlc_event_attach(em, it, onEvent, null) } }
    }

    override fun setSink(sink: PcmDeck.Sink?) {
        this.sink = sink
    }

    override fun load(mrl: String, startMs: Long, play: Boolean) {
        val media = if (JnaVlcBackend.isLocation(mrl)) lib.libvlc_media_new_location(vlc.handle, mrl) else lib.libvlc_media_new_path(vlc.handle, mrl)
        if (media == null) {
            eventThread.execute { sink?.event(VlcBackend.Event.ERROR) }
            return
        }
        if (startMs > 0) lib.libvlc_media_add_option(media, String.format(Locale.ROOT, ":start-time=%.3f", startMs / 1000.0))
        lib.libvlc_media_player_set_media(player, media)
        lib.libvlc_media_release(media)
        if (play) lib.libvlc_media_player_play(player)
    }

    override fun play() {
        lib.libvlc_media_player_play(player)
    }

    override fun pause() = lib.libvlc_media_player_set_pause(player, 1)
    override fun stop() = lib.libvlc_media_player_stop(player)
    override fun seek(positionMs: Long) = lib.libvlc_media_player_set_time(player, positionMs)
    override fun timeMs(): Long = lib.libvlc_media_player_get_time(player)
    override fun lengthMs(): Long = lib.libvlc_media_player_get_length(player)

    override fun release() {
        if (released) return
        released = true
        sink = null
        events?.let { em -> EVENTS.keys.forEach { lib.libvlc_event_detach(em, it, onEvent, null) } }
        lib.libvlc_media_player_release(player)
        eventThread.shutdown()
    }

    private companion object {
        val EVENTS = mapOf(
            LibVlc.MediaPlayerPlaying to VlcBackend.Event.PLAYING,
            LibVlc.MediaPlayerPaused to VlcBackend.Event.PAUSED,
            LibVlc.MediaPlayerEndReached to VlcBackend.Event.FINISHED,
            LibVlc.MediaPlayerEncounteredError to VlcBackend.Event.ERROR,
        )
    }
}
