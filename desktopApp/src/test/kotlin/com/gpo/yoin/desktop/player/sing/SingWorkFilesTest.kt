package com.gpo.yoin.desktop.player.sing

import java.io.File
import java.lang.ref.PhantomReference
import java.lang.ref.ReferenceQueue
import java.nio.FloatBuffer
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Sing's scratch files (YOI-139): on macOS a mapped file is unlinked at once; on Windows the delete fails while the
 * mapping lives, so the file is remembered and deleted once the GC has unmapped it. Either way nothing is left behind.
 */
class SingWorkFilesTest {
    private val dir: File = Files.createTempDirectory("sing-work").toFile()

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun scratch(): List<File> = dir.listFiles().orEmpty().filter { it.name.endsWith(".f32") }

    @Test
    fun scratchBuffersWorkAndTheirFilesGoOnceUnmapped() {
        val queue = ReferenceQueue<FloatBuffer>()
        val work = SingWorkFiles(dir)
        var buffer: FloatBuffer? = work.floats(100_000)
        buffer!!.put(99_999, 0.5f)
        assertEquals(0.5f, buffer.get(99_999))
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) {
            assertTrue(scratch().isEmpty(), "unlinked right after mapping")
        }
        val ref = PhantomReference(buffer, queue)
        work.close()
        @Suppress("UNUSED_VALUE")
        buffer = null
        // Windows: the file goes once the GC has unmapped it, at the next retry (on close, on the next song's scratch).
        var tries = 0
        while (scratch().isNotEmpty() && tries++ < 100) {
            System.gc()
            queue.remove(50)
            SingWorkFiles.retryLeftovers()
        }
        assertTrue(scratch().isEmpty(), "scratch left behind: ${scratch().map { it.name }}")
        ref.clear()
    }

    @Test
    fun aFetchedFileGoesOnClose() {
        val work = SingWorkFiles(dir)
        val song = work.file("flac").apply { writeBytes(ByteArray(10)) }
        work.close()
        assertFalse(song.exists())
    }

    @Test
    fun launchClearsLeftovers() {
        File(dir, "sing123.f32").writeBytes(ByteArray(8))
        SingWorkFiles.clear(dir)
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }
}
