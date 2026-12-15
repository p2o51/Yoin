package com.gpo.yoin.widget

import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.ConnectionPhase
import com.gpo.yoin.player.playableQueue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Starts an album or playlist from its first playable song, the way the Play widget's button does
 * ([WidgetPlayActivity]) and the watch's Continue playing / a memory's Play (wear/WearCommands) — or from a
 * song picked on the watch's track list, or shuffled by its Shuffle: waits for the active source, loads the album or playlist, plays it, and returns once the requested song actually plays.
 * False on a failure, an error or a timeout (the caller decides what to show instead). Artists have no single
 * queue to resume: always false.
 */
internal object EntityPlayback {

    suspend fun start(
        container: AppContainer,
        entity: WidgetEntity,
        id: MediaId,
        title: String,
        subtitle: String?,
        startTrackId: MediaId? = null,
        positionMs: Long = 0L,
        shuffle: Boolean = false,
    ): Boolean {
        val repository = container.repository
        val source = repository.awaitActiveSource(SOURCE_TIMEOUT_MS) ?: return false
        val shownSubtitle = subtitle?.takeIf { it.isNotBlank() }
        val (loaded: List<Track>, context: ActivityContext) = when (entity) {
            WidgetEntity.ALBUM -> {
                val album = runCatching { repository.getAlbum(id) }.getOrNull() ?: return false
                album.tracks to ActivityContext.Album(
                    albumId = id.toString(),
                    albumName = album.name.ifBlank { title },
                    artistName = album.artist ?: shownSubtitle,
                    artistId = album.artistId?.toString(),
                    coverArtId = CoverRef.toStorageKey(album.coverArt),
                )
            }
            WidgetEntity.PLAYLIST -> {
                val playlist = runCatching { repository.getPlaylist(id) }.getOrNull() ?: return false
                playlist.tracks to ActivityContext.Playlist(
                    playlistId = id.toString(),
                    playlistName = playlist.name.ifBlank { title },
                    owner = playlist.owner?.takeIf { it.isNotBlank() },
                    coverArtId = CoverRef.toStorageKey(playlist.coverArt),
                )
            }
            WidgetEntity.ARTIST -> return false
        }
        if (loaded.isEmpty()) return false
        val playback = container.playbackManager
        // Shuffle (the watch's track list) shuffles like the phone page's Shuffle button: Yoin's order, no song
        // picked. Otherwise a song the watch names — one picked on its track list, or (P2) the song it moves
        // over — is picked; with none, nobody picked a song: an Apple Music import first in line gives way to
        // the next that plays, and that song is the one to wait for.
        val tracks = if (shuffle) loaded.shuffled() else loaded
        val named = startTrackId?.takeIf { !shuffle }
            ?.let { wantedId -> tracks.indexOfFirst { it.id == wantedId } }
            ?.takeIf { it >= 0 }
        val startIndex = named ?: 0
        val explicit = named != null
        val wanted = playableQueue(tracks, startIndex = startIndex, explicitStart = explicit)
            .let { it.tracks[it.startIndex].id }
        playback.play(
            tracks = tracks,
            startIndex = startIndex,
            source = source,
            activityContext = context,
            shuffled = shuffle,
            explicitStart = explicit
        )
        // Wait until the REQUESTED track plays — the widget's Activity stays meanwhile as Spotify's App Remote
        // host. Only states about that track count: something already playing (or an old error) must not end
        // the wait before the request lands.
        val outcome = withTimeoutOrNull(PLAY_TIMEOUT_MS) {
            playback.playbackState.first { state ->
                val aboutWanted = state.currentTrack?.id == wanted || state.pendingTrack?.id == wanted
                aboutWanted && (state.isPlaying || state.connectionPhase == ConnectionPhase.Error)
            }
        }
        val started = outcome != null && outcome.connectionPhase != ConnectionPhase.Error
        if (started && positionMs > 0L) playback.seekTo(positionMs)
        return started
    }

    private const val SOURCE_TIMEOUT_MS = 8_000L
    private const val PLAY_TIMEOUT_MS = 6_000L
}
