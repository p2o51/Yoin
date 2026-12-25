package com.gpo.yoin.player

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test

/** A song picked in the queue is the one that plays, though the queue moved on between the tap and the start. */
class QueuePlaceTest {

    private fun placeOf(songs: String, ids: List<String>?, index: Int, entryId: String, song: String) = PlaybackState(
        queue = songs.map { track(it) },
        queueEntryIds = ids.orEmpty(),
    ).placeOf(index, entryId, "subsonic:$song")

    private fun track(song: Char) = Track(
        id = MediaId.subsonic(song.toString()),
        title = song.toString(),
        artist = null,
        artistId = null,
        album = null,
        albumId = null,
        coverArt = null,
        durationSec = null,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )

    @Test
    fun should_followTheEntry_when_aSongAboveItWasRemoved() {
        // a b c d, "c" picked at 2, then "b" goes.
        assertEquals(1, placeOf("acd", listOf("e0", "e2", "e3"), index = 2, entryId = "e2", song = "c"))
    }

    @Test
    fun should_stayWhereItWas_when_nothingMoved() {
        assertEquals(2, placeOf("abca", listOf("e0", "e1", "e2", "e3"), index = 2, entryId = "e2", song = "c"))
    }

    @Test
    fun should_tellTwoCopiesApart_when_theSongIsQueuedTwice() {
        assertEquals(2, placeOf("aba", listOf("e0", "e1", "e3"), index = 3, entryId = "e3", song = "a"))
    }

    @Test
    fun should_playNothing_when_theEntryHasLeft() {
        assertEquals(-1, placeOf("ab", listOf("e0", "e1"), index = 1, entryId = "e9", song = "b"))
    }

    @Test
    fun should_goByTheNearestCopyOfTheSong_when_entriesHaveNoIdOfTheirOwn() {
        assertEquals(2, placeOf("abc", ids = null, index = 2, entryId = "i2", song = "c"))
        // "b" at 1 went: "c" is one place up, and the "c" at the end is not the one.
        assertEquals(1, placeOf("acddc", ids = null, index = 2, entryId = "i2", song = "c"))
        assertEquals(-1, placeOf("ab", ids = null, index = 1, entryId = "i1", song = "c"))
    }
}
