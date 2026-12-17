package com.gpo.yoin.shared.sing

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest

/**
 * Sing results — the on-device engine's vocal tracks ([SingVocalTrack]): finished ones ([suffix]
 * `.vtrack`) and unfinished ones ([PARTIAL_SUFFIX], a song Sing stopped working on, carried on next
 * time) — least recently used out first once the directory passes [maxBytes] (1 GB unless set; a
 * 4-minute song at 44.1 kHz is ~64 MB). Partial files count and age like finished ones. A hit marks
 * the file used by moving its modification time to [clock]; nothing else is kept on the side, so a
 * cleared app cache is simply a cold cache. A file being written is [pin]ned: never evicted.
 *
 * Deleting: tracks are memory-mapped and nothing unmaps them but the GC. Windows refuses to delete a
 * file while a mapping of it is alive (and a name being deleted can't be made again), so every delete
 * here goes through [discard]: the file is moved aside under a unique name first (renaming under a
 * live mapping works, [SingVocalTrack] opens through NIO), which frees its name at once, then deleted.
 * A delete that fails leaves a [TOMBSTONE_SUFFIX] file, which [sweepTombstones] retries (at launch
 * through [clearParts], and on every [trim]). On macOS and Android the rename and delete simply
 * succeed, as the plain delete did.
 */
class SingCache(
    val dir: File,
    @Volatile var maxBytes: Long = DEFAULT_MAX_BYTES,
    private val clock: () -> Long = System::currentTimeMillis,
    private val suffix: String = SUFFIX,
) {
    private val pinned = HashSet<File>()

    /** The cached stream for [key], marked as just used; null on a miss. */
    @Synchronized
    fun get(key: String): File? {
        val file = fileFor(key)
        if (!file.isFile) return null
        file.setLastModified(clock())
        return file
    }

    /** [key]'s unfinished track, marked as just used; null when there is none. */
    @Synchronized
    fun getPartial(key: String): File? {
        val file = partialFile(key)
        if (!file.isFile) return null
        file.setLastModified(clock())
        return file
    }

    /** Where [key]'s unfinished track lives (kept, counted, evicted like a finished one). */
    fun partialFile(key: String): File {
        dir.mkdirs()
        return File(dir, name(key) + PARTIAL_SUFFIX)
    }

    /** Keeps [file] out of eviction while it's being written. */
    @Synchronized
    fun pin(file: File) {
        pinned += file
    }

    @Synchronized
    fun unpin(file: File) {
        pinned -= file
    }

    /** A scratch file next to the cache for [key], for [commit] to move in when it's complete. */
    fun partFile(key: String): File {
        dir.mkdirs()
        return File(dir, "${name(key)}$PART_SUFFIX")
    }

    /** Moves [part] in as [key]'s stream and evicts down to [maxBytes] (never the one just added). */
    @Synchronized
    fun commit(key: String, part: File): File {
        dir.mkdirs()
        val target = fileFor(key)
        discard(target)
        check(part.renameTo(target)) { "could not move ${part.name} into the Sing cache" }
        pinned -= part
        target.setLastModified(clock())
        trim(keep = target)
        return target
    }

    @Synchronized
    fun remove(key: String) {
        discard(fileFor(key))
        discard(partialFile(key))
    }

    /** Drops [key]'s unfinished track; its name is free for a new one at once, even while the old one is still mapped. */
    @Synchronized
    fun dropPartial(key: String): Boolean = discard(partialFile(key))

    @Synchronized
    fun clear() {
        dir.listFiles()?.forEach { discard(it) }
    }

    fun sizeBytes(): Long = entries().sumOf { it.length() }

    @Synchronized
    fun trim(keep: File? = null) {
        sweepTombstones()
        var total = sizeBytes()
        if (total <= maxBytes) return
        for (file in entries().sortedBy { it.lastModified() }) {
            if (total <= maxBytes) break
            if (file == keep || file in pinned) continue
            val length = file.length()
            if (discard(file)) total -= length
        }
    }

    fun fileFor(key: String): File = File(dir, name(key) + suffix)

    /**
     * Deletes scratch files left by work that never finished (a process that died mid-song); partial
     * tracks stay, to be carried on.
     */
    @Synchronized
    fun clearParts() {
        dir.listFiles { f -> f.isFile && (f.name.endsWith(PART_SUFFIX) || f.name.endsWith(REMAKE_SUFFIX)) }?.forEach { discard(it) }
        sweepTombstones()
    }

    /** Deletes the files [discard] moved aside and couldn't delete then (their mappings are gone by now, or at the next try). */
    @Synchronized
    fun sweepTombstones() {
        dir.listFiles { f -> f.isFile && f.name.endsWith(TOMBSTONE_SUFFIX) }?.forEach { it.delete() }
    }

    /** Files moved aside by [discard] and not deleted yet (still mapped, on Windows). */
    fun tombstones(): List<File> = dir.listFiles { f -> f.isFile && f.name.endsWith(TOMBSTONE_SUFFIX) }?.toList().orEmpty()

    /**
     * Deletes [file] so that its name is free at once: moved aside under a unique [TOMBSTONE_SUFFIX] name, then
     * deleted; a delete that fails (Windows, the file still mapped) leaves the tombstone for [sweepTombstones]. True
     * when the name is free (it was already, or the file is gone or moved aside).
     */
    fun discard(file: File): Boolean {
        if (!file.exists()) return true
        val tomb = File(file.parentFile, "${file.name}.${System.nanoTime()}$TOMBSTONE_SUFFIX")
        val moved = try {
            Files.move(file.toPath(), tomb.toPath())
            true
        } catch (_: IOException) {
            false
        }
        if (!moved) return file.delete() || !file.exists()
        tomb.delete()
        return true
    }

    private fun entries(): List<File> =
        dir.listFiles { f -> f.isFile && (f.name.endsWith(suffix) || f.name.endsWith(PARTIAL_SUFFIX)) }?.toList().orEmpty()

    companion object {
        const val DEFAULT_MAX_BYTES = 1L shl 30
        const val SUFFIX = ".m4a"
        const val PART_SUFFIX = ".part"

        /** A partial track being remade at the song's true length (gone once moved in). */
        const val REMAKE_SUFFIX = ".new"

        /** An unfinished vocal track, kept to be carried on. */
        const val PARTIAL_SUFFIX = ".vpart"

        /** A file [discard] moved aside and couldn't delete yet (still memory-mapped, on Windows). */
        const val TOMBSTONE_SUFFIX = ".gone"

        /**
         * A stream's key: the request's key (profile, provider, song) and the model that made it, so a
         * new model never plays an old result.
         */
        fun keyFor(requestKey: String, modelSha256: String): String = "$requestKey|$modelSha256"

        private fun name(key: String): String =
            MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }.take(40)
    }
}
