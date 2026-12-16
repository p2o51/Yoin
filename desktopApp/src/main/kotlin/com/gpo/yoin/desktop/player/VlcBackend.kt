package com.gpo.yoin.desktop.player

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * The slice of one libVLC media player that [VlcPlayerNative] drives: [JnaVlcBackend] in the app, a fake in tests (no
 * native VLC needed). Calls are made on [VlcPlayerNative]'s own thread only; events may arrive on any thread (the
 * backend's event thread) and must not call back into the backend there.
 */
interface VlcBackend {
    enum class Event { PLAYING, PAUSED, FINISHED, ERROR }

    fun setListener(listener: ((Event) -> Unit)?)

    /** Opens [mrl] (a URL or a local path) at [startMs]; plays it at once when [play], else waits for [play]. */
    fun load(mrl: String, startMs: Long, play: Boolean)
    fun play()
    fun pause()
    fun stop()
    fun seek(positionMs: Long)

    /** libVLC's volume in percent (0…100 here; libVLC would go to 200). */
    fun setVolume(percent: Int)

    /** The playing media's time and length in ms; -1 (or 0) while not known. */
    fun timeMs(): Long
    fun lengthMs(): Long
    fun release()

    /**
     * The song that follows the current one ([mrl], null: none) and its volume, kept up to date by [VlcPlayerNative].
     * A gapless backend ([GaplessVlcBackend]) starts it before the current one ends; the default player ignores it.
     */
    fun preloadNext(mrl: String?, volumePercent: Int) {}
}

/**
 * Where [VlcPlayerNative] runs: one thread for every engine call and event ([post]), a ticker ([every]) and blocking
 * side work ([background], the network probe). Tests run all three by hand.
 */
interface VlcThread {
    fun post(block: () -> Unit)
    fun every(periodMs: Long, block: () -> Unit): Cancellable
    fun background(block: () -> Unit)
    fun shutdown() {}

    companion object {
        /** The app's: one daemon thread "yoin-vlc", and daemon threads for the side work. */
        fun single(): VlcThread = object : VlcThread {
            private val exec: ScheduledExecutorService =
                Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "yoin-vlc").apply { isDaemon = true } }

            override fun post(block: () -> Unit) {
                if (exec.isShutdown) return
                exec.execute { runCatching(block).onFailure { System.err.println("[VlcPlayer] $it") } }
            }

            override fun every(periodMs: Long, block: () -> Unit): Cancellable {
                val f = exec.scheduleAtFixedRate({ runCatching(block) }, periodMs, periodMs, TimeUnit.MILLISECONDS)
                return Cancellable { f.cancel(false) }
            }

            override fun background(block: () -> Unit) {
                Thread({ runCatching(block) }, "yoin-vlc-probe").apply { isDaemon = true }.start()
            }

            override fun shutdown() {
                exec.shutdown()
            }
        }
    }
}

/** The libVLC folder the Windows app carries (no native code loaded here: the licenses view asks too, on any platform). */
object VlcBundle {
    /** -Dyoin.vlcDir, else the packaged app's resources' vlc/ folder, when it holds a libVLC. */
    fun dir(): File? = listOfNotNull(
        System.getProperty("yoin.vlcDir")?.let(::File),
        System.getProperty("compose.application.resources.dir")?.let { File(it, "vlc") },
    ).firstOrNull { dir -> dir.isDirectory && dir.listFiles().orEmpty().any { it.name.startsWith("libvlc.") || it.name.startsWith("libvlc-") } }
}
