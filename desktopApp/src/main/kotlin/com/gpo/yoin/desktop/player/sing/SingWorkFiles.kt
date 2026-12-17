package com.gpo.yoin.desktop.player.sing

import java.io.Closeable
import java.io.File
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.concurrent.ConcurrentHashMap

/**
 * One song's scratch space (Android's SingWorkDir): float buffers memory-mapped from files in [dir] rather than the
 * Java heap — the song decoded (2 × 4 B × 44 100 a second) and the separator's 22.05 kHz signals come to ~200 MB for
 * a 4-minute song, more than the app's heap should carry — each file deleted once mapped, so nothing stays behind if
 * the app dies; and the song's file when it had to be fetched ([file]), deleted on [close].
 *
 * On macOS the delete right after mapping unlinks the file and the mapping lives on. Windows refuses to delete a file
 * while a mapping of it is alive, and only the GC unmaps: such a file is remembered ([leftovers]) and deleted later —
 * on [close], when the next song's scratch is made, and at launch ([clear]) — instead of staying until the next launch
 * unnoticed.
 */
class SingWorkFiles(private val dir: File) : Closeable {
    private val open = mutableListOf<FloatBuffer>()
    private val files = mutableListOf<File>()

    init {
        dir.mkdirs()
        retryLeftovers()
    }

    fun floats(count: Int): FloatBuffer {
        require(count >= 0)
        val file = File.createTempFile("sing", ".f32", dir)
        try {
            val bytes = count.toLong() * 4
            // NIO (not RandomAccessFile): on Windows it opens with delete sharing, like the vocal tracks.
            val buffer = FileChannel.open(file.toPath(), StandardOpenOption.READ, StandardOpenOption.WRITE).use { channel ->
                channel.map(FileChannel.MapMode.READ_WRITE, 0, bytes).order(ByteOrder.nativeOrder()).asFloatBuffer()
            }
            synchronized(open) { open += buffer }
            return buffer
        } finally {
            deleteOrRemember(file)
        }
    }

    /** A new file here (the song fetched for decoding), deleted on [close]. */
    fun file(suffix: String): File = File.createTempFile("sing", ".$suffix", dir).also { synchronized(files) { files += it } }

    override fun close() {
        synchronized(open) { open.clear() }
        synchronized(files) {
            files.forEach(::deleteOrRemember)
            files.clear()
        }
        retryLeftovers()
    }

    companion object {
        /** Scratch files whose delete failed (still mapped, on Windows): retried until they go. */
        private val leftovers: MutableSet<File> = ConcurrentHashMap.newKeySet()

        private fun deleteOrRemember(file: File) {
            if (!file.delete() && file.exists()) leftovers += file
        }

        /** Deletes the scratch files that couldn't be deleted before. Returns how many are still there. */
        fun retryLeftovers(): Int {
            leftovers.removeIf { it.delete() || !it.exists() }
            return leftovers.size
        }

        /** Scratch files not deleted yet (for checks). */
        fun leftoverCount(): Int = leftovers.size

        /** Leftovers of an app that died mid-song. */
        fun clear(dir: File) {
            dir.listFiles()?.forEach { it.deleteRecursively() }
            retryLeftovers()
        }
    }
}
