package com.gpo.yoin.desktop.app

import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * One running Yoin per data directory, so two processes never write the same store.json over each other.
 *
 * The first launch holds an OS file lock on `<data dir>/instance.lock` (released by the OS however the process ends)
 * and listens on the Unix socket `<data dir>/instance.sock` ([socketFor]). A later launch finds the lock taken, asks the first over
 * the socket to bring its window to the front ([Outcome.HandedOff]) and quits; if the first doesn't answer it quits
 * with a message instead ([Outcome.Refused]). A separate data dir (`-Dyoin.desktop.dataDir`) is a separate instance.
 */
class SingleInstance private constructor(
    private val channel: FileChannel,
    private val lock: FileLock,
    private val server: ServerSocketChannel?,
    private val socket: Path,
) : AutoCloseable {
    sealed interface Outcome {
        /** This process is the one: keep [instance] open for as long as the app runs. */
        data class Primary(val instance: SingleInstance) : Outcome

        /** Another Yoin runs with this data dir and was asked to come to the front: quit. */
        data object HandedOff : Outcome

        /** Another Yoin holds this data dir but didn't answer: quit with a message. */
        data object Refused : Outcome
    }

    /** False when the socket couldn't be opened (a second launch then gets [Outcome.Refused] instead of a hand-off). */
    val listening: Boolean get() = server != null

    override fun close() {
        runCatching { server?.close() }
        runCatching { Files.deleteIfExists(socket) }
        runCatching { lock.release() }
        runCatching { channel.close() }
    }

    companion object {
        private const val ACTIVATE = "activate\n"
        private const val OK = "ok\n"

        /**
         * Takes [dir] for this process, or hands off to the process that has it. [onActivate] runs (on a background
         * thread) each time a later launch asks this one to come to the front.
         */
        fun acquire(dir: Path, onActivate: () -> Unit): Outcome {
            Files.createDirectories(dir)
            val socket = socketFor(dir)
            val channel = FileChannel.open(dir.resolve("instance.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            val lock = try {
                channel.tryLock()
            } catch (_: OverlappingFileLockException) {
                null // this JVM already holds it (tests)
            }
            if (lock == null) {
                channel.close()
                repeat(5) { attempt ->
                    if (signal(socket)) return Outcome.HandedOff
                    Thread.sleep(150L * (attempt + 1))
                }
                return Outcome.Refused
            }
            runCatching {
                channel.truncate(0)
                channel.write(ByteBuffer.wrap("${ProcessHandle.current().pid()}\n".toByteArray()), 0)
            }
            val server = runCatching {
                Files.deleteIfExists(socket) // left by a process that ended without closing
                ServerSocketChannel.open(StandardProtocolFamily.UNIX).apply { bind(UnixDomainSocketAddress.of(socket)) }
            }.onFailure { CrashLog.warn("instance", "no hand-off socket: ${it::class.java.simpleName}: ${it.message}") }.getOrNull()
            if (server != null) {
                Thread({ serve(server, onActivate) }, "yoin-single-instance").apply { isDaemon = true }.start()
            }
            return Outcome.Primary(SingleInstance(channel, lock, server, socket))
        }

        /**
         * `<dir>/instance.sock`, or — past the ~104-byte limit on a Unix socket's path — a short one in the temp dir
         * named after [dir], so every launch with the same data dir still finds it.
         */
        internal fun socketFor(dir: Path): Path {
            val inDir = dir.toAbsolutePath().resolve("instance.sock")
            if (inDir.toString().toByteArray().size <= 100) return inDir
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(dir.toAbsolutePath().toString().toByteArray())
            val name = "yoin-" + digest.take(8).joinToString("") { "%02x".format(it) } + ".sock"
            return Path.of(System.getProperty("java.io.tmpdir")).resolve(name)
        }

        private fun serve(server: ServerSocketChannel, onActivate: () -> Unit) {
            while (server.isOpen) {
                val client = runCatching { server.accept() }.getOrNull() ?: continue
                runCatching {
                    client.use { c ->
                        if (readLine(c) == ACTIVATE.trim()) {
                            c.write(ByteBuffer.wrap(OK.toByteArray()))
                            runCatching(onActivate)
                        }
                    }
                }
            }
        }

        /** Asks the process listening on [socket] to come to the front; true when it said so. */
        private fun signal(socket: Path): Boolean = runCatching {
            if (!Files.exists(socket)) return false
            SocketChannel.open(UnixDomainSocketAddress.of(socket)).use { c ->
                c.write(ByteBuffer.wrap(ACTIVATE.toByteArray()))
                readLine(c) == OK.trim()
            }
        }.getOrDefault(false)

        private fun readLine(c: SocketChannel): String {
            val out = StringBuilder()
            val one = ByteBuffer.allocate(1)
            while (out.length < 64) {
                one.clear()
                if (c.read(one) <= 0) break
                val ch = one.get(0).toInt().toChar()
                if (ch == '\n') break
                out.append(ch)
            }
            return out.toString()
        }
    }
}
