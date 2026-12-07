package com.gpo.yoin.data.playlist

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.source.PlaylistContents
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistMembershipIndexTest {

    private fun spotify(id: String, snapshot: String?) =
        Playlist(MediaId.spotify(id), id, null, null, songCount = 3, durationSec = null, canWrite = true, snapshotId = snapshot)

    private fun subsonic(id: String, changed: String?, songs: Int = 3) =
        Playlist(MediaId.subsonic(id), id, null, null, songCount = songs, durationSec = null, canWrite = true, updatedAt = changed)

    private fun holds(vararg ids: String) = PlaylistContents(ids.toSet(), latestAddedAt = null, complete = true)

    @Test
    fun should_readEachPlaylistOnce_andTrustTheAnswer_whileItsSnapshotIsUnchanged() = runTest {
        val index = PlaylistMembershipIndex()
        val reads = mutableListOf<String>()
        val read: suspend (Playlist) -> PlaylistContents? = { reads += it.id.rawId; holds("t1") }
        val lists = listOf(spotify("a", "s1"), spotify("b", "s1"))

        index.refresh("p", lists, read) { _, _ -> }
        index.refresh("p", lists, read) { _, _ -> }
        assertEquals(listOf("a", "b"), reads.sorted())

        // b was edited elsewhere: a new snapshot id, so only b is read again; until then the old answer shows.
        val edited = listOf(spotify("a", "s1"), spotify("b", "s2"))
        assertEquals(false, index.peek("p", edited[1])?.fresh)
        assertEquals(setOf("t1"), index.peek("p", edited[1])?.contents?.trackIds)
        index.refresh("p", edited, read) { _, _ -> }
        assertEquals(listOf("a", "b", "b"), reads.sorted())
    }

    @Test
    fun should_keySubsonicAnswersOnChangedAndSongCount_andReadUnversionedOnesEveryTime() = runTest {
        val index = PlaylistMembershipIndex()
        val reads = AtomicInteger()
        val read: suspend (Playlist) -> PlaylistContents? = { reads.incrementAndGet(); holds() }
        index.refresh("p", listOf(subsonic("a", "2026-12-01T00:00:00Z"), subsonic("b", null)), read) { _, _ -> }
        index.refresh("p", listOf(subsonic("a", "2026-12-01T00:00:00Z"), subsonic("b", null)), read) { _, _ -> }
        assertEquals(3, reads.get())
        assertFalse(index.peek("p", subsonic("a", "2026-12-01T00:00:00Z", songs = 4))!!.fresh)
        assertNull(index.peek("other-account", subsonic("a", "2026-12-01T00:00:00Z")))
    }

    @Test
    fun should_readAFewAtATime_andNoMoreThanTheBound() = runTest {
        val index = PlaylistMembershipIndex(maxConcurrent = 2, maxPlaylists = 5)
        var running = 0
        var peak = 0
        val answered = mutableListOf<String>()
        val lists = (1..8).map { spotify("p$it", "s") }
        index.refresh(
            "p",
            lists,
            read = {
                running++
                peak = maxOf(peak, running)
                delay(10)
                running--
                holds()
            },
        ) { playlist, _ -> answered += playlist.id.rawId }

        assertEquals(2, peak)
        assertEquals(listOf("p1", "p2", "p3", "p4", "p5"), answered.sorted())
    }

    @Test
    fun should_keepTheOldAnswer_when_aReadFails() = runTest {
        val index = PlaylistMembershipIndex()
        index.refresh("p", listOf(spotify("a", "s1")), { holds("t1") }) { _, _ -> }
        var reported: PlaylistContents? = holds()
        index.refresh("p", listOf(spotify("a", "s2")), { error("offline") }) { _, contents -> reported = contents }

        assertNull(reported)
        assertEquals(setOf("t1"), index.peek("p", spotify("a", "s2"))?.contents?.trackIds)
    }

    @Test
    fun should_showAWriteAtOnce_andReadThePlaylistAgainNextTime() = runTest {
        val index = PlaylistMembershipIndex(clock = { 1_765_000_000_000L })
        val a = spotify("a", "s1")
        index.refresh("p", listOf(a), { holds("t1", "t2") }) { _, _ -> }

        index.recordWrite("p", a.id, added = listOf("t3"), removed = listOf("t1"))

        val cached = index.peek("p", a)!!
        assertEquals(setOf("t2", "t3"), cached.contents.trackIds)
        assertFalse(cached.fresh)
        assertEquals(java.time.Instant.ofEpochMilli(1_765_000_000_000L).toString(), cached.contents.latestAddedAt)
        assertTrue(index.stale("p", listOf(a)).isNotEmpty())
    }
}
