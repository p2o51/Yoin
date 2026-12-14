package com.gpo.yoin.ui.settings.backup

import com.gpo.yoin.data.backup.BackupTrack
import com.gpo.yoin.data.backup.PlaylistBackupContent
import com.gpo.yoin.data.backup.RestoreTarget
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.transfer.ReviewRow
import com.gpo.yoin.data.transfer.ReviewStatus

/** A restore review long enough to scroll under the floating Create pill (YOI-54's screenshot, shortened). */
internal object RestoreReviewFixtures {
    val target = RestoreTarget("am", "Apple Music", MediaId.PROVIDER_APPLE_MUSIC)

    private val songs = listOf(
        Triple("Rising", "safmusic", 93),
        Triple("slide and escape", "safmusic", 101),
        Triple("no context", "safmusic", 260),
        Triple("Ain't for you", "ksr:3", 160),
        Triple("VORTEX", "ksr:3, otuyyuto, lymph", 156),
        Triple("Ryogoku", "ksr:3, HUGO", 111),
        Triple("偏執病", "LynxXxCERO:A", 185),
        Triple("golden slumbers", "niwathegarden", 204),
        Triple("color (bonus track)", "niwathegarden", 188),
        Triple("soluma", "niwathegarden", 172),
        Triple("floating", "niwathegarden", 199),
        Triple("concrete jungle", "niwathegarden", 231),
    )

    /** Positions the match didn't find. */
    private val notFound = setOf(8, 10)

    val backup = previewBackup().let { record ->
        record.copy(
            name = "niwa core vol.7",
            content = PlaylistBackupContent(
                tracks = songs.mapIndexed { index, (title, artist, seconds) ->
                    BackupTrack(title, listOf(artist), null, seconds, null, "spotify:t$index")
                },
                unexported = emptyList(),
            ),
        )
    }

    val rows: List<ReviewRow> = songs.mapIndexed { index, (title, artist, seconds) ->
        if (index in notFound) {
            ReviewRow(index, ReviewStatus.NotFound, emptyList(), 0, false)
        } else {
            ReviewRow(index, ReviewStatus.Matched, listOf(candidate(index, title, artist, seconds)), 0, true)
        }
    }

    val review = RestoreUiState.Review(target, rows)

    private fun candidate(index: Int, title: String, artist: String, seconds: Int) = Track(
        id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "am$index"),
        title = title,
        artist = artist,
        artistId = null,
        album = null,
        albumId = null,
        coverArt = null,
        durationSec = seconds,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )
}
