package com.gpo.yoin.data.album

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.shared.albumlink.AlbumLinkEdge
import com.gpo.yoin.shared.albumlink.AlbumLinks
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A song's score from the copies its album is linked to ([LinkedSongRatings]), as Now Playing reads it. */
class LinkedSongRatingsTest {

    private fun id(raw: String) = MediaId("spotify", raw)

    private fun track(raw: String, title: String, album: String, number: Int) = Track(
        id = id(raw),
        title = title,
        artist = "Taylor Swift",
        artistId = null,
        album = "Lover",
        albumId = id(album),
        coverArt = null,
        durationSec = 200,
        trackNumber = number,
        year = 2019,
        genre = null,
        userRating = null,
    )

    private val playing = track("t2", "Lover", "al-1", 2)
    private val albums = mapOf(
        id("al-1") to listOf(track("t1", "Cruel Summer", "al-1", 1), playing),
        id("al-2") to listOf(track("o1", "Cruel Summer", "al-2", 1), track("o2", "Lover", "al-2", 2)),
    )

    private fun ratings(scores: Map<MediaId, Float>) = { trackId: MediaId -> flowOf(scores[trackId]) }

    @Test
    fun should_showTheLinkedCopysScore_when_theAlbumsAreLinked() = runTest {
        val edges = MutableStateFlow(listOf(AlbumLinks.link("spotify", "al-1", "al-2", 1L)))
        val linked = LinkedSongRatings(
            edges = { edges },
            albumTracks = { albums[it] },
            rating = ratings(mapOf(id("o2") to 8f, id("o1") to 3f)),
        )
        assertEquals(8f, linked.observe(playing).first())
    }

    @Test
    fun should_showNothing_when_unlinkedOrTheCopyHasNoScore() = runTest {
        val none = LinkedSongRatings(
            edges = { flowOf(emptyList<AlbumLinkEdge>()) },
            albumTracks = { albums[it] },
            rating = ratings(mapOf(id("o2") to 8f)),
        )
        assertNull(none.observe(playing).first())

        val unscored = LinkedSongRatings(
            edges = { flowOf(listOf(AlbumLinks.link("spotify", "al-1", "al-2", 1L))) },
            albumTracks = { albums[it] },
            rating = ratings(mapOf(id("o1") to 3f)),
        )
        assertNull(unscored.observe(playing).first())
    }

    @Test
    fun should_showNothing_when_aCopyCantBeRead() = runTest {
        val linked = LinkedSongRatings(
            edges = { flowOf(listOf(AlbumLinks.link("spotify", "al-1", "al-2", 1L))) },
            albumTracks = { if (it == id("al-2")) error("offline") else albums[it] },
            rating = ratings(mapOf(id("o2") to 8f)),
        )
        assertNull(linked.observe(playing).first())
    }

    @Test
    fun should_dropTheScore_when_unlinked() = runTest {
        val edges = MutableStateFlow(listOf(AlbumLinks.link("spotify", "al-1", "al-2", 1L)))
        val linked = LinkedSongRatings(
            edges = { edges },
            albumTracks = { albums[it] },
            rating = ratings(mapOf(id("o2") to 8f)),
        )
        assertEquals(8f, linked.observe(playing).first())
        edges.value = AlbumLinks.unlink(edges.value, com.gpo.yoin.shared.albumlink.AlbumRef("spotify", "al-1"), 2L)
        assertNull(linked.observe(playing).map { it }.first())
    }
}
