package com.gpo.yoin.wear

import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearTrackListRules
import com.gpo.yoin.shared.wear.WearTrackRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WearTrackListsTest {

    private fun track(raw: String, title: String?, number: Int?, seconds: Int?, rating: ContentRating? = null) = Track(
        id = MediaId("spotify", raw),
        title = title,
        artist = "Weyes Blood",
        artistId = null,
        album = "Titanic Rising",
        albumId = null,
        coverArt = null,
        durationSec = seconds,
        trackNumber = number,
        year = null,
        genre = null,
        userRating = null,
        discNumber = 1,
        contentRating = rating,
    )

    @Test
    fun should_listEverySongWithThePhonesRatings_when_theWatchAsks() {
        val tracks = listOf(
            track("a", "A Lot's Gonna Change", 1, 254, ContentRating.Clean),
            track("b", "Andromeda", 2, 282, ContentRating.Explicit),
            track("c", null, null, null),
        )
        val list = WearTrackLists.build(
            WearEntity.ALBUM,
            "spotify:al",
            "Titanic Rising",
            "Weyes Blood",
            tracks,
            ratings = mapOf(MediaId("spotify", "b") to 8.6f, MediaId("spotify", "a") to null),
        )
        assertEquals(3, list.total)
        assertEquals(
            WearTrackRow("spotify:a", "A Lot's Gonna Change", "Weyes Blood", 254_000L, 1, 1, explicit = false),
            list.tracks[0],
        )
        assertTrue(list.tracks[1].explicit)
        assertEquals(8.6f, list.tracks[1].rating)
        assertNull(list.tracks[0].rating)
        // A song with no title or length still lists (the watch numbers it by place).
        assertEquals("", list.tracks[2].title)
        assertEquals(0L, list.tracks[2].durationMs)
        assertEquals(3, WearTrackListRules.number(WearEntity.ALBUM, list.tracks[2], 2))
    }

    @Test
    fun should_dropABlankSubtitle_when_thePlaylistHasNoOwner() {
        val list = WearTrackLists.build(WearEntity.PLAYLIST, "spotify:pl", "Mix", " ", emptyList(), emptyMap())
        assertNull(list.subtitle)
        assertEquals(0, list.total)
    }
}
