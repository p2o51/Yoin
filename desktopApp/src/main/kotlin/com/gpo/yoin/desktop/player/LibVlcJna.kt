package com.gpo.yoin.desktop.player

import com.gpo.yoin.desktop.DesktopOs
import com.gpo.yoin.desktop.app.CrashLog
import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import java.io.File

/**
 * The few functions of libVLC 3's C API (vlc/libvlc*.h, LGPL-2.1-or-later) that [JnaVlcBackend] calls, bound with JNA.
 * Written for Yoin (Apache-2.0) in place of vlcj, so the Windows app carries no GPL code: Yoin's own code plus libVLC.
 * Every handle is an opaque [Pointer]; strings go to libVLC as UTF-8 (what it expects on every platform, file paths
 * included), set when the library is loaded ([VlcLibrary]).
 */
@Suppress("FunctionName", "LocalVariableName")
internal interface LibVlc : Library {
    /** `void (*libvlc_callback_t)(const libvlc_event_t *event, void *user_data)`; the event starts with its `int type`. */
    fun interface EventCallback : Callback {
        fun invoke(event: Pointer?, userData: Pointer?)
    }

    /** `void (*libvlc_audio_play_cb)(void *data, const void *samples, unsigned count, int64_t pts)`. */
    fun interface AudioPlayCallback : Callback {
        fun invoke(data: Pointer?, samples: Pointer?, count: Int, pts: Long)
    }

    /** The pause, resume and flush callbacks: `void (*)(void *data, int64_t pts)`. */
    fun interface AudioTimeCallback : Callback {
        fun invoke(data: Pointer?, pts: Long)
    }

    /** The drain and cleanup callbacks: `void (*)(void *data)`. */
    fun interface AudioDrainCallback : Callback {
        fun invoke(data: Pointer?)
    }

    /** `int (*libvlc_audio_setup_cb)(void **data, char *format, unsigned *rate, unsigned *channels)`: 0 to play. */
    fun interface AudioSetupCallback : Callback {
        fun invoke(data: Pointer?, format: Pointer?, rate: Pointer?, channels: Pointer?): Int
    }

    fun libvlc_get_version(): String?
    fun libvlc_new(argc: Int, argv: Array<String>): Pointer?
    fun libvlc_release(instance: Pointer)

    fun libvlc_media_new_location(instance: Pointer, mrl: String): Pointer?
    fun libvlc_media_new_path(instance: Pointer, path: String): Pointer?
    fun libvlc_media_add_option(media: Pointer, option: String)
    fun libvlc_media_release(media: Pointer)

    fun libvlc_media_player_new(instance: Pointer): Pointer?
    fun libvlc_media_player_release(player: Pointer)
    fun libvlc_media_player_set_media(player: Pointer, media: Pointer?)
    fun libvlc_media_player_play(player: Pointer): Int
    fun libvlc_media_player_set_pause(player: Pointer, doPause: Int)
    fun libvlc_media_player_stop(player: Pointer)
    fun libvlc_media_player_set_time(player: Pointer, timeMs: Long)
    fun libvlc_media_player_get_time(player: Pointer): Long
    fun libvlc_media_player_get_length(player: Pointer): Long
    fun libvlc_audio_set_volume(player: Pointer, volume: Int): Int

    // Decoded audio handed to Yoin instead of a sound card (the amem output; the gapless prototype, GaplessVlcBackend).
    fun libvlc_audio_set_callbacks(
        player: Pointer, play: AudioPlayCallback, pause: AudioTimeCallback?, resume: AudioTimeCallback?,
        flush: AudioTimeCallback?, drain: AudioDrainCallback?, opaque: Pointer?,
    )
    fun libvlc_audio_set_format_callbacks(player: Pointer, setup: AudioSetupCallback, cleanup: AudioDrainCallback?)

    fun libvlc_media_player_event_manager(player: Pointer): Pointer?
    fun libvlc_event_attach(manager: Pointer, type: Int, callback: EventCallback, userData: Pointer?): Int
    fun libvlc_event_detach(manager: Pointer, type: Int, callback: EventCallback, userData: Pointer?)

    companion object {
        // libvlc_event_e (vlc/libvlc_events.h, libVLC 3): the media player's events start at 0x100.
        const val MediaPlayerPlaying = 0x104
        const val MediaPlayerPaused = 0x105
        const val MediaPlayerEndReached = 0x109
        const val MediaPlayerEncounteredError = 0x10a
    }
}

/** One libVLC instance (`libvlc_instance_t`) and the library it came from; [release] frees it once. */
internal class LibVlcInstance(val lib: LibVlc, val handle: Pointer, val version: String) {
    private var released = false

    @Synchronized
    fun release() {
        if (released) return
        released = true
        lib.libvlc_release(handle)
    }
}

/**
 * Finds and starts libVLC: the copy bundled with the app first ([VlcBundle]: the packaged app's resources' `vlc/`, with
 * libvlc.dll, libvlccore.dll and plugins/, or -Dyoin.vlcDir), else an installed VLC.
 *
 * As vlcj did: when VLC_PLUGIN_PATH isn't set already, it is set to the folder's plugins/ (through the C runtime's
 * `_putenv` on Windows, `setenv` elsewhere: Java can't change its own environment), and libvlccore is loaded from the
 * same folder before libvlc so the bundled one is used, never another on the system path.
 */
object VlcLibrary {
    /** libVLC arguments: no video, quiet, HTTP streams reconnect by themselves, no network metadata lookups. */
    val ARGS = listOf("--no-video", "--quiet", "--no-metadata-network-access", "--http-reconnect", "--network-caching=1500")

    private const val PLUGIN_ENV = "VLC_PLUGIN_PATH"

    /** Held so JNA never lets go of the preloaded libvlccore. */
    @Volatile private var coreLibrary: NativeLibrary? = null

    /** A started libVLC, or null (with the reason on stderr) when none loads. */
    internal fun loadOrNull(extraArgs: List<String> = emptyList()): LibVlcInstance? = runCatching {
        val dir = VlcBundle.dir() ?: installedDir()
        val lib = load(dir) ?: run {
            System.err.println("[VlcPlayer] libVLC not found (bundled: ${VlcBundle.dir() ?: "none"})")
            return@runCatching null
        }
        val version = lib.libvlc_get_version().orEmpty()
        if ((version.substringBefore('.').trim().toIntOrNull() ?: 0) < 3) {
            System.err.println("[VlcPlayer] libVLC $version is too old (3.0 or later needed)")
            return@runCatching null
        }
        // How long libVLC takes to start (it loads every plugin the first time): in yoin.log, to compare starts.
        val startedAt = System.nanoTime()
        val args = ARGS + extraArgs
        val handle = lib.libvlc_new(args.size, args.toTypedArray()) ?: run {
            System.err.println("[VlcPlayer] libvlc_new failed (libVLC $version from ${dir ?: "the system"})")
            return@runCatching null
        }
        CrashLog.info("vlc", "libVLC $version ready in ${(System.nanoTime() - startedAt) / 1_000_000} ms from ${dir ?: "the system"}")
        LibVlcInstance(lib, handle, version)
    }.onFailure { System.err.println("[VlcPlayer] libVLC failed to load: $it") }.getOrNull()

    /** libvlc from [dir] (null: the system's library path), its plugin path set first. */
    private fun load(dir: File?): LibVlc? {
        val options = mapOf(Library.OPTION_STRING_ENCODING to "UTF-8")
        if (dir == null) {
            if (DesktopOs.isWindows || DesktopOs.isMac) return null
            return runCatching { Native.load("vlc", LibVlc::class.java, options) }.getOrNull()
        }
        val libvlc = libraryFile(dir, "libvlc") ?: return null
        System.err.println("[VlcPlayer] libVLC from $dir")
        pluginDir(dir)?.let(::setPluginPath)
        // libvlc links libvlccore: load the one beside it first, so it is the one used.
        libraryFile(dir, "libvlccore")?.let { core -> runCatching { NativeLibrary.getInstance(core.absolutePath) }.onSuccess { coreLibrary = it } }
        return Native.load(libvlc.absolutePath, LibVlc::class.java, options)
    }

    private fun libraryFile(dir: File, name: String): File? =
        listOf("$name.dll", "$name.dylib", "$name.so", "$name.so.5", "$name.so.9").map { File(dir, it) }.firstOrNull { it.isFile }

    /** plugins/ beside the library (Windows, the bundle), or one folder up (VLC.app's Contents/MacOS/lib). */
    private fun pluginDir(dir: File): File? =
        listOf(File(dir, "plugins"), File(dir.parentFile ?: dir, "plugins")).firstOrNull { it.isDirectory }

    private fun setPluginPath(plugins: File) {
        if (!System.getenv(PLUGIN_ENV).isNullOrEmpty()) return
        runCatching {
            if (DesktopOs.isWindows) {
                Native.load("msvcrt", WindowsCrt::class.java)._putenv("$PLUGIN_ENV=${plugins.absolutePath}")
            } else {
                Native.load("c", PosixC::class.java).setenv(PLUGIN_ENV, plugins.absolutePath, 1)
            }
        }.onFailure { System.err.println("[VlcPlayer] couldn't set $PLUGIN_ENV: $it") }
    }

    /** An installed VLC's library folder, when there is one (vlcj looked there too). */
    private fun installedDir(): File? {
        val candidates = when {
            DesktopOs.isWindows -> listOfNotNull(System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)")).map { File(it, "VideoLAN\\VLC") }
            DesktopOs.isMac -> listOf(File("/Applications/VLC.app/Contents/MacOS/lib"))
            else -> emptyList()
        }
        return candidates.firstOrNull { libraryFile(it, "libvlc") != null }
    }

    @Suppress("FunctionName")
    internal interface WindowsCrt : Library {
        fun _putenv(assignment: String): Int
    }

    internal interface PosixC : Library {
        fun setenv(name: String, value: String, overwrite: Int): Int
    }
}
