package com.gpo.yoin.desktop.player

import java.io.File
import java.util.Locale
import uk.co.caprica.vlcj.binding.support.runtime.RuntimeUtil
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.factory.discovery.strategy.LinuxNativeDiscoveryStrategy
import uk.co.caprica.vlcj.factory.discovery.strategy.NativeDiscoveryStrategy
import uk.co.caprica.vlcj.factory.discovery.strategy.OsxNativeDiscoveryStrategy
import uk.co.caprica.vlcj.factory.discovery.strategy.WindowsNativeDiscoveryStrategy
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter

/**
 * [VlcBackend] on vlcj 4 (libVLC 3). The only file that touches vlcj: vlcj is on the app's runtime classpath only off
 * the Mac (desktopApp/build.gradle.kts), so the Mac app neither ships nor loads it.
 */
internal class VlcjBackend(private val factory: MediaPlayerFactory) : VlcBackend {
    private val player: MediaPlayer = factory.mediaPlayers().newMediaPlayer()
    @Volatile private var listener: ((VlcBackend.Event) -> Unit)? = null

    init {
        player.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer: MediaPlayer) = send(VlcBackend.Event.PLAYING)
            override fun paused(mediaPlayer: MediaPlayer) = send(VlcBackend.Event.PAUSED)
            override fun finished(mediaPlayer: MediaPlayer) = send(VlcBackend.Event.FINISHED)
            override fun error(mediaPlayer: MediaPlayer) = send(VlcBackend.Event.ERROR)
        })
    }

    private fun send(event: VlcBackend.Event) {
        listener?.invoke(event)
    }

    override fun setListener(listener: ((VlcBackend.Event) -> Unit)?) {
        this.listener = listener
    }

    override fun load(mrl: String, startMs: Long, play: Boolean) {
        val options = if (startMs > 0) arrayOf(String.format(Locale.ROOT, ":start-time=%.3f", startMs / 1000.0)) else emptyArray()
        if (play) player.media().play(mrl, *options) else player.media().prepare(mrl, *options)
    }

    override fun play() = player.controls().play()
    override fun pause() = player.controls().setPause(true)
    override fun stop() = player.controls().stop()
    override fun seek(positionMs: Long) = player.controls().setTime(positionMs)

    override fun setVolume(percent: Int) {
        player.audio().setVolume(percent)
    }

    override fun timeMs(): Long = player.status().time()
    override fun lengthMs(): Long = player.status().length()

    override fun release() {
        player.release()
        factory.release()
    }
}

/**
 * Finds libVLC: the copy bundled with the app first (the packaged app's resources, `vlc/` beside the app's other
 * resources: libvlc.dll, libvlccore.dll and plugins/), or -Dyoin.vlcDir; else an installed VLC (vlcj's own discovery).
 */
object VlcLibrary {
    /** libVLC arguments: no video, quiet, HTTP streams reconnect by themselves, no network metadata lookups. */
    val ARGS = listOf("--no-video", "--quiet", "--no-metadata-network-access", "--http-reconnect", "--network-caching=1500")

    /** A libVLC media-player factory, or null (with the reason on stderr) when no libVLC loads. */
    fun factoryOrNull(extraArgs: List<String> = emptyList()): MediaPlayerFactory? = runCatching {
        val bundled = VlcBundle.dir()
        val strategies = listOfNotNull(bundled?.let(::BundledStrategy)) + listOf(
            WindowsNativeDiscoveryStrategy(), LinuxNativeDiscoveryStrategy(), OsxNativeDiscoveryStrategy(),
        )
        val discovery = NativeDiscovery(*strategies.toTypedArray())
        if (!discovery.discover()) {
            System.err.println("[VlcPlayer] libVLC not found (bundled: ${bundled ?: "none"})")
            return@runCatching null
        }
        System.err.println("[VlcPlayer] libVLC from ${discovery.discoveredPath()}")
        // How long libVLC takes to start (it loads every plugin the first time): in yoin.log, to compare starts.
        val startedAt = System.nanoTime()
        MediaPlayerFactory(discovery, ARGS + extraArgs).also {
            com.gpo.yoin.desktop.app.CrashLog.info("vlc", "libVLC ready in ${(System.nanoTime() - startedAt) / 1_000_000} ms from ${discovery.discoveredPath()}")
        }
    }.onFailure { System.err.println("[VlcPlayer] libVLC failed to load: $it") }.getOrNull()

    /** The bundled folder as a discovery strategy; the OS's own strategy sets the plugin path (VLC_PLUGIN_PATH on Windows). */
    private class BundledStrategy(private val dir: File) : NativeDiscoveryStrategy {
        private val os: NativeDiscoveryStrategy = when {
            RuntimeUtil.isWindows() -> WindowsNativeDiscoveryStrategy()
            RuntimeUtil.isMac() -> OsxNativeDiscoveryStrategy()
            else -> LinuxNativeDiscoveryStrategy()
        }

        override fun supported(): Boolean = dir.isDirectory
        override fun discover(): String = dir.absolutePath
        override fun onFound(path: String): Boolean = os.onFound(path)
        override fun onSetPluginPath(path: String): Boolean = os.onSetPluginPath(path)
    }
}
