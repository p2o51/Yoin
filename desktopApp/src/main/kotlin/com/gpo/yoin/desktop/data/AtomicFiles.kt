package com.gpo.yoin.desktop.data

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions

/** Whole-file writes that never leave a half-written file behind. */
object AtomicFiles {
    private val ownerOnly = PosixFilePermissions.fromString("rw-------")
    private val posix = "posix" in java.nio.file.FileSystems.getDefault().supportedFileAttributeViews()

    /**
     * Writes [bytes] to [target] (owner-only permissions): into [tmp] beside it, fsynced, then renamed over [target]
     * in one step, and the directory fsynced so the rename itself survives a power cut. A failure at any point leaves
     * [target] as it was and throws.
     */
    fun write(target: Path, bytes: ByteArray, tmp: Path = target.resolveSibling("${target.fileName}.tmp")) {
        Files.createDirectories(target.parent)
        val options = setOf(StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
        try {
            // Owner-only from the start where the file system has POSIX permissions (not on Windows: the user's profile
            // folder is already private there).
            val attrs = if (posix) arrayOf(PosixFilePermissions.asFileAttribute(ownerOnly)) else emptyArray()
            FileChannel.open(tmp, options, *attrs).use { ch ->
                val buf = ByteBuffer.wrap(bytes)
                while (buf.hasRemaining()) ch.write(buf)
                ch.force(true)
            }
            runCatching { Files.setPosixFilePermissions(tmp, ownerOnly) }
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Exception) {
            runCatching { Files.deleteIfExists(tmp) }
            throw e
        }
        // Not every file system lets a directory be opened for fsync; the rename is still atomic without it.
        runCatching { FileChannel.open(target.parent, StandardOpenOption.READ).use { it.force(true) } }
    }
}
