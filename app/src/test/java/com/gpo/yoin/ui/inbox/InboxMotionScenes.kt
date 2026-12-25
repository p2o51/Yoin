package com.gpo.yoin.ui.inbox

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track

/** States of the Inbox's sheets for the motion tests and renders, no pictures or network needed. */
internal object InboxMotionScenes {

    fun replace(loading: Boolean, results: Int) = InboxPlaylistReplaceSearch(
        position = 0,
        originalTitle = "Lantern",
        originalArtist = "Aoi Mori",
        query = "Lantern Aoi Mori",
        results = List(results) { track(it) },
        loading = loading,
    )

    private fun track(i: Int) = Track(
        id = MediaId.spotify("t$i"),
        title = "Lantern $i",
        artist = "Aoi Mori",
        artistId = null,
        album = "Harbor",
        albumId = null,
        coverArt = null,
        durationSec = 200 + i,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )
}
