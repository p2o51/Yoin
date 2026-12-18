package com.gpo.yoin.desktop.player.sing

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel

/**
 * One song's scratch space (Android's SingWorkDir): float buffers memory-mapped from files in [dir] rather than the
 * Java heap — the song decoded (2 × 4 B × 44 100 a second) and the separator's 22.05 kHz signals come to ~200 MB for
 * a 4-minute song, more than the app's heap should carry — each file unlinked once mapped, so nothing stays behind if
 * the app dies; and the song's file when it had to be fetched ([file]), deleted on [close].
 */
class SingWorkFiles(private val dir: File) : Closeable {
    private val open = mutableListOf<FloatBuffer>()
    private val files = mutableListOf<File>()

    init {
        dir.mkdirs()
    }

    fun floats(count: Int): FloatBuffer {
        require(count >= 0)
        val file = File.createTempFile("sing", ".f32", dir)
        try {
            RandomAccessFile(file, "rw").use { raf ->
                val bytes = count.toLong() * 4
                raf.setLength(bytes)
                val buffer = raf.channel.map(FileChannel.MapMode.READ_WRITE, 0, bytes).order(ByteOrder.nativeOrder()).asFloatBuffer()
                synchronized(open) { open += buffer }
                return buffer
            }
        } finally {
            file.delete()
        }
    }

    /** A new file here (the song fetched for decoding), deleted on [close]. */
    fun file(suffix: String): File = File.createTempFile("sing", ".$suffix", dir).also { synchronized(files) { files += it } }

    override fun close() {
        synchronized(open) { open.clear() }
        synchronized(files) {
            files.forEach { it.delete() }
            files.clear()
        }
    }

    companion object {
        /** Leftovers of an app that died mid-song. */
        fun clear(dir: File) {
            dir.listFiles()?.forEach { it.deleteRecursively() }
        }
    }
}
