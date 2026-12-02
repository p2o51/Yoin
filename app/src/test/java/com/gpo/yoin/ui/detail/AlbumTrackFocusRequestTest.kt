package com.gpo.yoin.ui.detail

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumTrackFocusRequestTest {

    @After
    fun clear() {
        AlbumTrackFocusRequest.takeFor("album-1", listOf("song-1", "song-2"))
        AlbumTrackFocusRequest.takeFor("album-2", listOf("song-3"))
    }

    @Test
    fun should_beTakenOnce_when_albumAndTrackMatch() {
        AlbumTrackFocusRequest.request(songId = "song-2", albumId = "album-1")
        assertTrue(AlbumTrackFocusRequest.waitsFor("album-1"))
        assertFalse(AlbumTrackFocusRequest.waitsFor("album-2"))
        assertNull(AlbumTrackFocusRequest.takeFor("album-2", listOf("song-2")))
        assertEquals("song-2", AlbumTrackFocusRequest.takeFor("album-1", listOf("song-1", "song-2")))
        assertNull(AlbumTrackFocusRequest.takeFor("album-1", listOf("song-1", "song-2")))
    }

    @Test
    fun should_stayPending_until_tracksArriveOnMatchingAlbum() {
        AlbumTrackFocusRequest.request(songId = "song-1", albumId = "album-1")
        assertNull(AlbumTrackFocusRequest.takeFor("album-1", emptyList()))
        assertEquals("song-1", AlbumTrackFocusRequest.takeFor("album-1", listOf("song-1")))
    }
}
