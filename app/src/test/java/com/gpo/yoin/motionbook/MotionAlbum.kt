package com.gpo.yoin.motionbook

import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookNote
import com.gpo.yoin.data.album.AlbumScrapbookPlays
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumScrapbookUiState
import com.gpo.yoin.ui.detail.AlbumSong
import com.gpo.yoin.ui.detail.buildAlbumScrapbook

/** The motion book's album (made up): [MotionSong]'s album, with a few of the listener's marks on it. */
internal object MotionAlbum {
    private val titles = listOf(
        "Morning Glass", MotionSong.Title, "Afterglow", "Paper Lanterns", "Radio Sea",
        "City Lights", "Names in the Flame", "Orchard Road", "Folded Summer", "Carry Me Home",
    )
    private val durations = listOf(198, 214, 187, 241, 203, 176, 229, 192, 208, 265)
    private val now = 1_764_000_000_000L

    val content = AlbumDetailUiState.Content(
        albumId = "subsonic:album-1",
        albumName = MotionSong.Album,
        artistName = MotionSong.Artist,
        artistId = "subsonic:artist-1",
        coverArtId = null,
        coverArtUrl = MotionSong.CoverUrl,
        year = 2024,
        songCount = titles.size,
        totalDuration = durations.sum(),
        songs = titles.mapIndexed { i, title ->
            AlbumSong("subsonic:t${i + 1}", title, MotionSong.Artist, i + 1, durations[i], isStarred = i == 1)
        },
        averageTrackRating = 8.4f,
        ratedTrackCount = 3,
        lastPlayedAt = now - 3_600_000L,
    )

    private fun track(n: Int) = MediaId(MediaId.PROVIDER_SUBSONIC, "t$n")

    private val data = AlbumScrapbookData(
        ratings = mapOf(track(2) to 9f, track(4) to 8.5f, track(10) to 7.5f),
        notes = mapOf(
            track(2) to listOf(AlbumScrapbookNote("n1", "the strings at the bridge", 141_000L, now - 86_400_000L)),
            track(4) to listOf(AlbumScrapbookNote("n2", "sounds like a summer evening", 62_000L, now - 172_800_000L)),
        ),
        playCounts = mapOf(track(1) to 4, track(2) to 12, track(4) to 7, track(10) to 3),
        plays = AlbumScrapbookPlays(count = 26, firstPlayedAt = now - 40 * 86_400_000L, lastPlayedAt = now - 3_600_000L),
        ownHasRecords = true,
    )

    val scrapbook: AlbumScrapbookUiState get() = AlbumScrapbookUiState.Ready(buildAlbumScrapbook(content, data, nowMillis = now))
}
