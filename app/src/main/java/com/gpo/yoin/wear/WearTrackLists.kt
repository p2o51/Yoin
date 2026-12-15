package com.gpo.yoin.wear

import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearTrackList
import com.gpo.yoin.shared.wear.WearTrackListRules
import com.gpo.yoin.shared.wear.WearTrackRow
import com.gpo.yoin.shared.wear.WearTracksAnswer
import com.gpo.yoin.shared.wear.WearTracksError
import com.gpo.yoin.shared.wear.WearTracksRequest
import kotlinx.coroutines.CancellationException

/**
 * The songs of an album or playlist for the watch's track list (docs/wear.md): read the way the phone's own
 * album / playlist page reads them ([com.gpo.yoin.data.repository.YoinRepository.getAlbum] /
 * `getPlaylist`, through its detail cache), so Subsonic, Apple Music and Spotify all answer, with the
 * phone's ratings. Only for the account in use — another account's ids mean nothing to the active service.
 */
internal object WearTrackLists {

    suspend fun answer(container: AppContainer, request: WearTracksRequest): WearTracksAnswer {
        val repository = container.repository
        val id = MediaId.parseOrNull(request.id) ?: return failure(WearTracksError.NOT_FOUND)
        // Play services may have just started Yoin's process: the source is built a beat after launch.
        val source = repository.awaitActiveSource(SOURCE_TIMEOUT_MS)
        if (source == null || repository.currentProfileId() != request.profileId || source.id != id.provider) {
            return failure(WearTracksError.NO_ACCOUNT)
        }
        val loaded = try {
            when (request.entity) {
                WearEntity.ALBUM -> repository.getAlbum(id)?.let { album ->
                    Loaded(album.name, album.artist, album.tracks)
                }
                WearEntity.PLAYLIST -> repository.getPlaylist(id)?.let { playlist ->
                    Loaded(playlist.name, playlist.owner, playlist.tracks)
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            return failure(WearTracksError.FAILED)
        } ?: return failure(WearTracksError.NOT_FOUND)
        if (loaded.tracks.isEmpty()) return failure(WearTracksError.NOT_FOUND)
        val ratings = runCatching { repository.getRatings(loaded.tracks.map(Track::id)) }.getOrDefault(emptyMap())
            .mapValues { it.value.rating }
        val list = build(request.entity, request.id, loaded.title, loaded.subtitle, loaded.tracks, ratings)
        return WearTracksAnswer(ok = true, list = WearTrackListRules.fit(list))
    }

    /** The list as the watch shows it, apart from the repository so it can be tested. */
    internal fun build(
        entity: WearEntity,
        id: String,
        title: String,
        subtitle: String?,
        tracks: List<Track>,
        ratings: Map<MediaId, Float?>,
    ): WearTrackList = WearTrackList(
        entity = entity,
        id = id,
        title = title,
        subtitle = subtitle?.takeIf { it.isNotBlank() },
        tracks = tracks.map { track ->
            WearTrackRow(
                id = track.id.toString(),
                title = track.title.orEmpty(),
                artist = track.artist?.takeIf { it.isNotBlank() },
                durationMs = (track.durationSec ?: 0) * 1_000L,
                number = track.trackNumber,
                disc = track.discNumber,
                explicit = track.isExplicit,
                rating = ratings[track.id],
            )
        },
        total = tracks.size,
    )

    private class Loaded(val title: String, val subtitle: String?, val tracks: List<Track>)

    private fun failure(error: WearTracksError) = WearTracksAnswer(ok = false, error = error)

    private const val SOURCE_TIMEOUT_MS = 5_000L
}
