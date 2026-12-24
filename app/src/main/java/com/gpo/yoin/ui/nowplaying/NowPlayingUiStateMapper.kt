package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.R
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.spotify.isSpotifyNonSong
import com.gpo.yoin.player.ConnectionPhase
import com.gpo.yoin.player.PlaybackService
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.player.PlayingFormat
import com.gpo.yoin.player.SpatialAudioState
import com.gpo.yoin.player.SpotifyConnectFailure
import com.gpo.yoin.player.spatialPlaybackOf
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.playingFormatTags
import com.gpo.yoin.ui.component.shownAlbum
import com.gpo.yoin.ui.component.transcodedFrom

/** Pure projection from combined playback, lyrics, rating, and track-action inputs to [NowPlayingUiState]. */
internal fun buildBaseNowPlayingUiState(
    state: PlaybackState,
    activityContext: ActivityContext,
    lyricsState: LyricsUiState,
    rating: Float?,
    trackActions: TrackActionsState,
    preload: LyricsPreloadState,
    resolveCoverUrl: (CoverRef?, Int) -> String?,
): NowPlayingUiState {
    val song = state.currentTrack
    val pending = state.pendingTrack
    val songKey = song?.id?.toString()
    val lyricsOwned = songKey != null && lyricsState.ownerSongId == songKey
    val preloaded = if (lyricsOwned) null else songKey?.let(preload.lyricsBySongId::get)
    fun coverUrlFor(track: com.gpo.yoin.data.model.Track, sizePx: Int): String? =
        state.trackCoverUrls[track.id] ?: resolveCoverUrl(track.coverArt, sizePx)
    return when {
        state.connectionPhase == ConnectionPhase.Error && song != null ->
            NowPlayingUiState.ConnectError(
                songTitle = song.title.orEmpty(),
                artist = song.artist.orEmpty(),
                coverArtUrl = coverUrlFor(song, CoverSizes.heroPx),
                message = state.connectionErrorMessage?.let { UiText.Raw(it) }
                    ?: UiText.Res(R.string.np_msg_playback_interrupted),
                opensSpotify = state.connectionFailure == SpotifyConnectFailure.SpotifyAsleep,
            )

        song != null -> NowPlayingUiState.Playing(
            songTitle = song.title.orEmpty(),
            artist = song.artist.orEmpty(),
            albumName = song.shownAlbum,
            coverArtUrl = coverUrlFor(song, CoverSizes.heroPx),
            isPlaying = state.playWhenReady,
            durationMs = state.duration,
            songId = song.id.toString(),
            rating = rating,
            isStarred = trackActions.favorite.favorite,
            favoriteQuietFlips = trackActions.favorite.quietFlips,
            libraryMembership = if (trackActions.membershipTrackId == song.id) {
                trackActions.membership
            } else {
                LibraryMembership.Unknown
            },
            libraryActionInFlight = song.id in trackActions.workingTrackIds,
            lyrics = when {
                lyricsOwned -> lyricsState.lyrics
                preloaded != null -> preloaded.lines
                else -> emptyList()
            },
            lyricCredits = when {
                lyricsOwned -> lyricsState.credits
                preloaded != null -> preloaded.credits
                else -> null
            },
            showLyricsTranslation = lyricsState.showTranslation && lyricsOwned,
            lyricsActionInFlight = lyricsState.actionInFlight,
            lyricsLoading = if (lyricsOwned) lyricsState.loading else preloaded == null,
            upNextLyrics = preload.upNextTimed?.takeIf { it.songId != song.id.toString() },
            queue = state.queue.mapIndexed { index, queueSong ->
                QueueItem(
                    songId = queueSong.id.toString(),
                    title = queueSong.title.orEmpty(),
                    artist = queueSong.artist.orEmpty(),
                    coverArtUrl = coverUrlFor(queueSong, CoverSizes.rowPx),
                    entryId = state.queueEntryIds.getOrNull(index) ?: "i$index",
                    userQueued = index in state.userQueued,
                )
            },
            currentQueueIndex = state.currentIndex,
            upcomingQueue = state.upcoming,
            queueEdit = state.queueEdit,
            playMode = state.playMode,
            albumId = song.albumId?.toString(),
            artistId = song.artistId?.toString(),
            activityContext = activityContext,
            serviceFeatures = ServiceFeatureCatalog.forProvider(song.id.provider),
            spineFacts = song.spineSourceFacts(),
            playingOn = state.spotifyDevice,
            isExplicit = song.isExplicit,
            isSong = !isSpotifyNonSong(song),
            temporary = if (song.isTemporary) {
                NowPlayingTemporaryUi(
                    entryId = song.extras[com.gpo.yoin.data.model.Track.EXTRA_INBOX_ENTRY].orEmpty(),
                    from = song.extras[com.gpo.yoin.data.model.Track.EXTRA_INBOX_FROM],
                )
            } else {
                null
            },
        )

        state.connectionPhase == ConnectionPhase.Connecting && pending != null ->
            NowPlayingUiState.Launching(
                songTitle = pending.title.orEmpty(),
                artist = pending.artist.orEmpty(),
                albumName = pending.shownAlbum,
                coverArtUrl = coverUrlFor(pending, CoverSizes.heroPx),
                durationMs = pending.durationSec?.times(1_000L) ?: 0L,
                hint = UiText.Res(R.string.np_msg_connecting_spotify),
            )

        state.connectionPhase == ConnectionPhase.Error && pending != null ->
            NowPlayingUiState.ConnectError(
                songTitle = pending.title.orEmpty(),
                artist = pending.artist.orEmpty(),
                coverArtUrl = coverUrlFor(pending, CoverSizes.heroPx),
                message = state.connectionErrorMessage?.let { UiText.Raw(it) }
                    ?: UiText.Res(R.string.np_msg_couldnt_start),
                opensSpotify = state.connectionFailure == SpotifyConnectFailure.SpotifyAsleep,
            )

        else -> NowPlayingUiState.Idle
    }
}

/** Attaches decoded audio format tags, transcode info, and spatial playback state to a Playing UI snapshot. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun applyAudioFormatToUiState(
    base: NowPlayingUiState,
    state: PlaybackState,
    playing: PlayingFormat?,
    dlna: Boolean,
    spatial: SpatialAudioState,
): NowPlayingUiState {
    val song = state.currentTrack
    if (base !is NowPlayingUiState.Playing || song == null) return base
    val decoded = playing?.takeIf { !dlna && it.mediaId == song.id.toString() }?.decoded
    val delivery = if (dlna || song.id.provider != MediaId.PROVIDER_SUBSONIC) {
        null
    } else {
        PlaybackService.streamDeliveryFor(song.id.rawId)?.takeIf { it.transcoded }
    }
    return base.copy(
        formatTags = playingFormatTags(
            source = song.audioFormat,
            decoded = decoded,
            transcodeFormat = delivery?.format,
            transcodeKbps = delivery?.maxBitRateKbps,
        ),
        transcodedFrom = transcodedFrom(song.audioFormat, delivery?.maxBitRateKbps),
        spatialPlayback = spatialPlaybackOf(decoded?.channels, spatial),
    )
}
