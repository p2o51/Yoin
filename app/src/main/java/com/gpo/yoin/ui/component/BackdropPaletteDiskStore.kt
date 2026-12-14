package com.gpo.yoin.ui.component

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Covers' backdrop colours kept across launches (YOI-74). The in-memory palette cache started empty on
 * every cold start, so every cover card on the first screen — Home's Jump Back In, Activities, Library's
 * grid — painted the theme's container colour and then sprang to its cover's colours once the cover
 * had been decoded and read again: colour fills that "materialise" after the page is up. Read here at
 * process start, a cover read in an earlier session has its colours in the first frame.
 *
 * One small file in the cache dir (the colours can always be read again): a line per cover, the
 * SHA-256 of its normalised cover key (never the url, which can carry an account's token), then the
 * base and accent ARGB. Most recently used first, at most [MaxEntries]. Loaded on a background thread
 * started from [YoinApplication]; written there too, a moment after the last new colour.
 */
internal class BackdropPaletteDiskStore(private val file: File) {
    /** hash → (base, accent), most recently used last. Guarded by itself. */
    private val entries = object : LinkedHashMap<String, Long>(MaxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean = size > MaxEntries
    }
    private val loaded = CountDownLatch(1)
    private val thread = HandlerThread("yoin-palette-store").apply { start() }
    private val handler = Handler(thread.looper)
    private val flush = Runnable { write() }

    fun startLoading() {
        handler.post {
            runCatching { read() }
            loaded.countDown()
        }
    }

    /**
     * The colours kept for [key] (a normalised cover key), or null. The first call may wait up to
     * [FirstReadWaitMs] for the file — read on a background thread from process start, it is in long
     * before the first screen composes.
     */
    fun get(key: String): Pair<Int, Int>? {
        if (loaded.count > 0L && !loaded.await(FirstReadWaitMs, TimeUnit.MILLISECONDS)) return null
        val packed = synchronized(entries) { entries[hash(key)] } ?: return null
        return (packed ushr 32).toInt() to packed.toInt()
    }

    fun put(key: String, base: Int, accent: Int) {
        val packed = (base.toLong() shl 32) or (accent.toLong() and 0xFFFFFFFFL)
        val changed = synchronized(entries) { entries.put(hash(key), packed) != packed }
        if (changed) {
            handler.removeCallbacks(flush)
            handler.postDelayed(flush, FlushDelayMs)
        }
    }

    /** Writes now, on the caller's thread (tests). */
    internal fun flushForTest() {
        handler.removeCallbacks(flush)
        write()
    }

    private fun read() {
        if (!file.exists()) return
        val lines = file.readLines()
        if (lines.firstOrNull() != Header) return
        synchronized(entries) {
            // Written most recent first: put oldest first, so the order of use comes back.
            lines.drop(1).asReversed().forEach { line ->
                val parts = line.split(' ')
                if (parts.size != 3 || parts[0].length != HashChars) return@forEach
                val base = parts[1].toLongOrNull(16) ?: return@forEach
                val accent = parts[2].toLongOrNull(16) ?: return@forEach
                if (!entries.containsKey(parts[0])) entries[parts[0]] = (base shl 32) or (accent and 0xFFFFFFFFL)
            }
        }
    }

    private fun write() {
        val snapshot = synchronized(entries) { entries.entries.map { it.key to it.value } }.asReversed()
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.bufferedWriter().use { out ->
                out.write(Header)
                out.write("\n")
                snapshot.forEach { (hash, packed) ->
                    out.write(hash)
                    out.write(" ")
                    out.write(Integer.toHexString((packed ushr 32).toInt()))
                    out.write(" ")
                    out.write(Integer.toHexString(packed.toInt()))
                    out.write("\n")
                }
            }
            if (!tmp.renameTo(file)) tmp.delete()
        }
    }

    companion object {
        private const val Header = "yoin-backdrop-palettes 1"
        private const val MaxEntries = 4096
        private const val HashChars = 64
        private const val FirstReadWaitMs = 60L
        private const val FlushDelayMs = 2_000L

        fun create(context: Context): BackdropPaletteDiskStore =
            BackdropPaletteDiskStore(File(context.cacheDir, "backdrop_palettes.txt"))

        private const val Hex = "0123456789abcdef"

        // Composition asks on every pass for every card: hash each key once.
        private val hashes = java.util.concurrent.ConcurrentHashMap<String, String>()

        private fun hash(key: String): String = hashes[key] ?: run {
            val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
            val hex = buildString(HashChars) {
                digest.forEach { byte ->
                    val v = byte.toInt() and 0xFF
                    append(Hex[v ushr 4])
                    append(Hex[v and 0x0F])
                }
            }
            if (hashes.size > MaxEntries * 2) hashes.clear()
            hashes[key] = hex
            hex
        }
    }
}
