package com.gpo.yoin.data.playlist

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.playlist.FakePlaylistBackend.Call
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistEditApplierTest {

    private val backend = FakePlaylistBackend()
    private val road = backend.playlist("road", "Road")
    private val night = backend.playlist("night", "Night", songs = listOf("t1", "x", "t1"))
    private val song = Track(id = MediaId.subsonic("t1"), title = "Song", artist = "Artist", album = null, albumId = null, artistId = null, coverArt = null, durationSec = null, trackNumber = null, year = null, genre = null, userRating = null, isStarred = false)

    private fun ids(vararg raw: String) = raw.map { MediaId.subsonic(it) }

    @Test
    fun should_sendOneAddPerPlaylist_andOneRemovePerPlaylist_when_applyingSeveralSongs() = runTest {
        val tracks = ids("t1", "t2", "t3")
        val result = PlaylistEditApplier(backend).apply(
            listOf(PlaylistEdit.Add(road.id, "Road"), PlaylistEdit.Remove(night.id, "Night")),
            tracks,
            likeTrack = null,
        )

        assertTrue(result.failed.isEmpty())
        assertEquals(
            listOf(Call("add", "road", listOf("t1", "t2", "t3")), Call("remove", "night", listOf("t1", "t2", "t3"))),
            backend.calls.sortedBy { it.kind },
        )
        assertEquals(listOf("x"), backend.songs[night.id])
    }

    @Test
    fun should_splitAddsIntoBatches_when_morePlaylistSongsThanTheServiceTakesAtOnce() = runTest {
        val tracks = (1..250).map { MediaId.subsonic("s$it") }
        PlaylistEditApplier(backend, batchSize = 100).apply(listOf(PlaylistEdit.Add(road.id, "Road")), tracks, null)

        assertEquals(listOf(100, 100, 50), backend.calls.map { it.tracks.size })
        assertEquals(tracks.map { it.rawId }, backend.songs[road.id])
    }

    @Test
    fun should_createThenFill_andReportEachPlaylistOnItsOwn() = runTest {
        backend.failAdd += night.id
        backend.failCreate += "Broken"
        val result = PlaylistEditApplier(backend, concurrency = 1).apply(
            listOf(
                PlaylistEdit.Create("Fresh"),
                PlaylistEdit.Create("Broken"),
                PlaylistEdit.Add(road.id, "Road"),
                PlaylistEdit.Add(night.id, "Night"),
                PlaylistEdit.Like(true, "Liked"),
            ),
            ids("t1"),
            likeTrack = song,
        )

        assertEquals(listOf("Fresh", "Road", "Liked"), result.applied.map { it.edit.name })
        assertEquals(listOf("Broken", "Night"), result.failed.map { it.edit.name })
        val created = result.applied.first().createdId!!
        assertEquals(listOf("t1"), backend.songs[created])
        assertEquals(Call("add", created.rawId, listOf("t1")), backend.calls[1])
        assertTrue(backend.liked.value)
    }

    @Test
    fun should_keepAPlaylistThatCouldNotBeFilled_andNameIt() = runTest {
        backend.failAdd += MediaId.subsonic("new-1")
        val result = PlaylistEditApplier(backend).apply(listOf(PlaylistEdit.Create("Half")), ids("t1"), null)

        val failed = result.failed.single()
        assertEquals(MediaId.subsonic("new-1"), failed.createdId)
        assertTrue(backend.songs.containsKey(MediaId.subsonic("new-1")))
    }

    @Test
    fun should_putBackWhatWentThrough_when_undone() = runTest {
        backend.failAdd += night.id
        val applier = PlaylistEditApplier(backend, concurrency = 1)
        backend.songs[night.id] = mutableListOf("t9")
        val result = applier.apply(
            listOf(
                PlaylistEdit.Add(road.id, "Road"),
                PlaylistEdit.Add(night.id, "Night"),
                PlaylistEdit.Create("Fresh"),
                PlaylistEdit.Like(true, "Liked"),
            ),
            ids("t1"),
            likeTrack = song,
        )
        backend.calls.clear()

        val notUndone = applier.undo(result, ids("t1"), song)

        assertTrue(notUndone.isEmpty())
        assertEquals(
            listOf(Call("unlike", "t1"), Call("delete", "new-1"), Call("remove", "road", listOf("t1"))),
            backend.calls,
        )
        assertEquals(emptyList<String>(), backend.songs[road.id])
        assertEquals(listOf("t9"), backend.songs[night.id])
    }
}
