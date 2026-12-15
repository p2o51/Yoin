package com.gpo.yoin.desktop.player

import com.gpo.yoin.desktop.app.CrashLog
import kotlin.random.Random

/**
 * Yoin's player on Windows (and Linux): libVLC through Yoin's own JNA binding ([JnaVlcBackend]), bundled with the
 * Windows app (docs/windows.md).
 *
 * The queue, play modes, Play next / Add to queue, ReplayGain, stream quality, skipping broken songs and reconnecting
 * dropped streams are [MacDesktopPlayer]'s — the same code as on the Mac, so both keep one contract — over
 * [VlcPlayerNative], which plays the part of the Mac's AVQueuePlayer engine on libVLC. What libVLC decodes as it is
 * ([MacStreams.vlcPlayable]: Ogg, Opus, APE, WMA… too) streams as the file; DSD is transcoded.
 *
 * Off the Mac there is no MusicKit (Apple Music songs are skipped with a notice) and no gapless hand-over (libVLC opens
 * the next song when one ends). Now Playing and media keys are Windows' System Media Transport Controls
 * ([WindowsMediaControls]).
 */
class VlcDesktopPlayer internal constructor(
    private val engine: VlcPlayerNative,
    private val core: MacDesktopPlayer,
) : DesktopPlayer by core {
    constructor(
        engine: VlcPlayerNative,
        clock: () -> Long = { System.nanoTime() / 1_000_000 },
        random: Random = Random.Default,
        schedule: (delayMs: Long, block: () -> Unit) -> Cancellable = { d, b -> MacDesktopPlayer.scheduleOnTimer(d, b) },
    ) : this(engine, MacDesktopPlayer(engine, clock, random, MacStreams::vlcPlayable, schedule))

    override fun release() {
        core.release()
        engine.release()
    }

    companion object {
        /** The player over the bundled (or an installed) libVLC; null when no libVLC loads. */
        fun createOrNull(): VlcDesktopPlayer? = runCatching {
            VlcLibrary.loadOrNull()?.let { vlc ->
                // YOI-80 W6: the gapless prototype (libVLC decodes, Yoin plays the PCM) only when asked for.
                val backend = if (GaplessFlag.enabled()) {
                    CrashLog.info("vlc", "gapless prototype on (YOIN_GAPLESS)")
                    GaplessVlcBackend.create(vlc)
                } else {
                    JnaVlcBackend(vlc)
                }
                VlcDesktopPlayer(VlcPlayerNative(backend, mediaControls = SystemMediaControls.forThisOs))
            }
        }.onFailure { System.err.println("[VlcPlayer] not available: $it") }.getOrNull()
    }
}
