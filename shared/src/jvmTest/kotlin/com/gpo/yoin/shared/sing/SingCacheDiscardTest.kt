package com.gpo.yoin.shared.sing

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Deleting vocal tracks that are still memory-mapped (YOI-139). On Windows a mapped file can't be deleted and a name
 * being deleted can't be made again, so [SingCache] moves files aside before deleting them. These pass the same way
 * on macOS / Linux (the file is simply gone); the Windows CI job is the one that proves the point.
 */
class SingCacheDiscardTest {
    private val dir: File = Files.createTempDirectory("sing-cache-discard").toFile()
    private val cache = SingCache(dir, suffix = SingVocalTrack.SUFFIX)
    private val key = SingCache.keyFor("song", "model")

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun track(file: File, rate: Int = 8_000, frames: Int = 3 * SingVocalTrack.BLOCK_FRAMES): SingVocalTrack =
        SingVocalTrack.create(file, rate, frames)

    /** A finished track at [file]: every frame's vocal written, stamped complete. */
    private fun finished(file: File, frames: Int = 3 * SingVocalTrack.BLOCK_FRAMES) {
        val t = track(file, frames = frames)
        val zeros = java.nio.FloatBuffer.wrap(FloatArray(frames))
        t.writeVocal(0, frames, zeros, zeros)
        t.finish()
    }

    @Test
    fun aMappedPartialTrackIsDroppedAndItsNameIsFreeAtOnce() {
        val old = track(cache.partialFile(key))
        old.writeVocal(0, 16, java.nio.FloatBuffer.wrap(FloatArray(16) { 0.25f }), java.nio.FloatBuffer.wrap(FloatArray(16) { -0.25f }))

        assertTrue(cache.dropPartial(key), "the name is freed")
        assertFalse(cache.partialFile(key).exists(), "nothing under the partial track's name")
        assertEquals(null, cache.getPartial(key))

        // The engine's retry makes a new partial track under the same name while the old one is still mapped.
        val fresh = track(cache.partialFile(key))
        assertTrue(cache.partialFile(key).isFile)
        assertEquals(cache.partialFile(key), fresh.file)
        // The old mapping is still readable (nothing unmapped it).
        assertEquals(0.25f, old.vocalLeft(3), 1e-3f)
        assertEquals(-0.25f, old.vocalRight(3), 1e-3f)
    }

    @Test
    fun aFinishedTrackCanBeReplacedWhileItIsMapped() {
        val first = cache.partFile(key)
        finished(first)
        val kept = cache.commit(key, first)
        val reader = assertNotNull(SingVocalTrack.open(kept), "a reader maps the kept track")

        val second = cache.partFile(key)
        finished(second, frames = 2 * SingVocalTrack.BLOCK_FRAMES)
        val replaced = cache.commit(key, second)
        assertEquals(kept, replaced)
        assertEquals(2 * SingVocalTrack.BLOCK_FRAMES, SingVocalTrack.open(replaced)?.frames, "the new track is under the name")
        assertEquals(3 * SingVocalTrack.BLOCK_FRAMES, reader.frames)
    }

    @Test
    fun removeAndTrimFreeNamesOfMappedTracks() {
        val a = SingCache.keyFor("a", "model")
        val b = SingCache.keyFor("b", "model")
        val ta = cache.partFile(a).also { finished(it) }.let { cache.commit(a, it) }
        val held = SingVocalTrack.open(ta)
        cache.remove(a)
        assertFalse(cache.fileFor(a).exists())
        assertNotNull(held)

        cache.partFile(b).also { finished(it) }.let { cache.commit(b, it) }
        val mapped = SingVocalTrack.open(cache.fileFor(b))
        cache.maxBytes = 1
        cache.trim()
        assertFalse(cache.fileFor(b).exists(), "trimmed although mapped")
        assertNotNull(mapped)
        assertEquals(0L, cache.sizeBytes())
    }

    @Test
    fun tombstonesAreSweptAtLaunch() {
        // What a failed delete leaves (Windows, the file still mapped then); this launch nothing maps it.
        val tomb = File(dir, "abc${SingVocalTrack.SUFFIX}.123${SingCache.TOMBSTONE_SUFFIX}").apply { writeBytes(ByteArray(64)) }
        val part = File(dir, "abc${SingCache.PART_SUFFIX}").apply { writeBytes(ByteArray(8)) }
        val partial = cache.partialFile(key).apply { writeBytes(ByteArray(8)) }
        assertEquals(listOf(tomb), cache.tombstones())
        cache.clearParts()
        assertFalse(tomb.exists())
        assertFalse(part.exists())
        assertTrue(partial.exists(), "partial tracks stay, to be carried on")
        assertTrue(cache.tombstones().isEmpty())
    }

    @Test
    fun discardingNothingIsFine() {
        assertTrue(cache.discard(File(dir, "missing")))
        assertTrue(cache.dropPartial(key))
    }
}
