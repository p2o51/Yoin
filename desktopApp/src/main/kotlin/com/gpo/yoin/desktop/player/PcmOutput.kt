package com.gpo.yoin.desktop.player

import java.nio.ByteOrder
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine

/** Signed 16-bit PCM in the machine's byte order (libVLC's "S16N"), interleaved: what [PcmOutput] plays. */
data class PcmFormat(val rate: Int, val channels: Int) {
    val frameBytes: Int get() = channels * 2
    fun msOf(frames: Long): Long = if (rate > 0) frames * 1000 / rate else 0
}

/**
 * One continuous sound output that PCM is written to (the gapless prototype, [GaplessVlcBackend]): as long as the
 * format stays the same, the next song's samples follow the last one's with nothing in between. [JavaSoundOutput] in
 * the app, a recorder in tests.
 */
interface PcmOutput {
    /** The open format, or null. */
    val format: PcmFormat?

    /** Opens [format]; if another format is open, plays out what was written first, then reopens (the only gap). */
    fun open(format: PcmFormat)

    /** Writes whole frames; blocks while the output's buffer is full (that paces the writer). */
    fun write(data: ByteArray, offset: Int, length: Int)

    /** Frames heard since [open] (written frames minus what is still buffered). */
    fun framesPlayed(): Long

    fun pause()
    fun resume()

    /** Drops what is buffered and not yet heard (a seek, a new song). */
    fun flush()
    fun close()
}

/**
 * [PcmOutput] on Java Sound: one `SourceDataLine` of the default mixer, which on Windows is DirectSound (OpenJDK's only
 * Windows backend: 8 / 16-bit, 1–2 channels, shared mode). Its buffer is [BUFFER_MS], so volume changes and pauses act
 * within that.
 */
class JavaSoundOutput : PcmOutput {
    /** Volatile: [framesPlayed] and [write] read it without the monitor, which [open] holds while the old line drains. */
    @Volatile private var line: SourceDataLine? = null
    override var format: PcmFormat? = null
        private set
    private var paused = false

    @Synchronized
    override fun open(format: PcmFormat) {
        if (this.format == format && line != null) return
        // The old line plays out first (the new song's position counts from the new line, 0 meanwhile).
        val old = line
        line = null
        old?.drain()
        old?.close()
        val af = AudioFormat(format.rate.toFloat(), 16, format.channels, true, ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN)
        val l = AudioSystem.getSourceDataLine(af)
        l.open(af, (format.rate * format.frameBytes * BUFFER_MS / 1000).toInt())
        if (!paused) l.start()
        line = l
        this.format = format
    }

    override fun write(data: ByteArray, offset: Int, length: Int) {
        val l = line ?: return
        var off = offset
        var left = length
        while (left > 0) {
            val n = l.write(data, off, left)
            // 0 after a flush or close: the rest of this chunk isn't wanted any more.
            if (n <= 0) return
            off += n
            left -= n
        }
    }

    override fun framesPlayed(): Long = line?.longFramePosition ?: 0

    @Synchronized
    override fun pause() {
        paused = true
        line?.stop()
    }

    @Synchronized
    override fun resume() {
        paused = false
        line?.start()
    }

    @Synchronized
    override fun flush() {
        line?.flush()
    }

    @Synchronized
    override fun close() {
        line?.close()
        line = null
        format = null
    }

    companion object {
        const val BUFFER_MS = 200L
    }
}

/**
 * Something [GaplessVlcBackend] runs every chunk through on its writer thread, before the song's volume and the
 * output: Sing's vocal removal (YOI-139, `player/sing/SingPcmStage`). Never given by default.
 */
fun interface PcmStage {
    /**
     * [data] is whole [format] frames of the song libVLC was given as [mrl]; [songFrame] is the song's frame of its
     * first frame by the backend's count (where the song was opened or sought to, plus the frames taken since).
     * Changes [data] in place; must not block.
     */
    fun process(mrl: String, format: PcmFormat, songFrame: Long, data: ByteArray)

    /** The backend dropped what it had and starts anew (a load, a seek, a stop); any thread. */
    fun flushed() {}
}
