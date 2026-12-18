package com.gpo.yoin.data.repository

import com.gpo.yoin.data.cache.DetailCacheStore
import com.gpo.yoin.data.local.ActivityActionType
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.local.PlayHistory
import com.gpo.yoin.data.local.TrackAlbumLink
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.spotify.SpotifyActivityArtistArtwork
import com.gpo.yoin.data.source.spotify.SpotifyMusicSource
import com.gpo.yoin.data.source.spotify.SpotifyPlayHistoryObject
import com.gpo.yoin.data.source.spotify.SpotifyPortraitPassEnd
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitGate
import com.gpo.yoin.util.runSuspendCatching
import java.time.Instant
import java.util.LinkedHashMap
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Owns play history recording, local & Spotify recent activity feeds, artist portrait enrichment,
 * visit telemetry, and listening/engagement aggregations.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class PlaybackActivityRepository(
    private val activeSource: StateFlow<MusicSource?>,
    private val activeProfileId: StateFlow<String?>,
    private val database: YoinDatabase,
    private val detailCacheStore: DetailCacheStore? = null,
    private val spotifyRateLimitGate: SpotifyRateLimitGate? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val spotifyActivityArtwork by lazy {
        SpotifyActivityArtistArtwork(
            homeCache = database.spotifyHomeCacheDao(),
            libraryCache = database.spotifyLibraryCacheDao(),
            activityEvents = database.activityEventDao(),
            detailCache = detailCacheStore,
            rateLimitGate = spotifyRateLimitGate,
            clock = clock,
        )
    }

    /**
     * Records a play in local history and Activities. When [playedAtMs] is supplied (e.g. a play
     * delivered from Wear), duplicate deliveries for the exact same track and timestamp are ignored.
     */
    suspend fun recordPlay(
        track: Track,
        durationMs: Long,
        completedPercent: Float,
        activityContext: ActivityContext = ActivityContext.None,
        playedAtMs: Long? = null,
        targetProfileId: String? = null,
    ) {
        val profileId = targetProfileId ?: activeProfileId.value ?: return
        // A temporary track (an Inbox entry's own audio) is never listening: no history, stats, recents or taste.
        if (track.isTemporary) return
        val playedAt = playedAtMs ?: clock()
        if (playedAtMs != null &&
            database.playHistoryDao().countAt(track.id.rawId, track.id.provider, profileId, playedAtMs) > 0
        ) {
            return
        }
        database.playHistoryDao().insert(
            PlayHistory(
                songId = track.id.rawId,
                profileId = profileId,
                provider = track.id.provider,
                title = track.title.orEmpty(),
                artist = track.artist.orEmpty(),
                album = track.album.orEmpty(),
                albumId = track.albumId?.rawId.orEmpty(),
                coverArtId = CoverRef.toStorageKey(track.coverArt),
                playedAt = playedAt,
                durationMs = durationMs,
                completedPercent = completedPercent,
            ),
        )
        database.activityEventDao().insert(
            buildPlaybackActivity(track, activityContext, profileId).copy(timestamp = playedAt),
        )
        track.albumId?.rawId?.takeIf { it.isNotBlank() }?.let { albumId ->
            database.trackAlbumLinkDao().upsert(
                TrackAlbumLink(
                    profileId = profileId,
                    provider = track.id.provider,
                    trackId = track.id.rawId,
                    albumId = albumId,
                    source = TrackAlbumLink.SOURCE_PLAY,
                    updatedAt = clock(),
                ),
            )
        }
    }

    fun getRecentHistory(limit: Int = 50): Flow<List<PlayHistory>> =
        combine(activeSource, activeProfileId) { source, profileId ->
            source?.id to profileId
        }.flatMapLatest { (provider, profileId) ->
            if (provider == null || profileId.isNullOrBlank()) {
                return@flatMapLatest flowOf(emptyList())
            }
            database.playHistoryDao().getRecentHistory(profileId, provider, limit)
        }

    fun observeMostRecentPlay(): Flow<PlayHistory?> =
        combine(activeSource, activeProfileId) { source, profileId ->
            source?.id to profileId
        }.flatMapLatest { (provider, profileId) ->
            if (provider == null || profileId.isNullOrBlank()) {
                return@flatMapLatest flowOf(null)
            }
            database.playHistoryDao().observeMostRecent(profileId, provider)
        }
            .distinctUntilChangedBy { play -> play?.id }

    fun getRecentActivities(limit: Int = 20): Flow<List<ActivityEvent>> =
        combine(activeSource, activeProfileId) { source, profileId ->
            source?.id to profileId
        }.flatMapLatest { (provider, profileId) ->
            if (provider == null || profileId.isNullOrBlank()) {
                return@flatMapLatest flowOf(emptyList())
            }
            database.activityEventDao().getRecentEvents(profileId, provider, limit * 8)
        }
            .map { events -> collapseToLatestUnique(events).take(limit) }

    /**
     * Fetches Spotify recently-played history and maps each play into deduplicated album, primary
     * artist, and song [ActivityEvent] entries enriched with locally cached artist portraits.
     */
    suspend fun getSpotifyRecentActivities(limit: Int = 20): List<ActivityEvent> {
        val source = activeSource.value as? SpotifyMusicSource ?: return emptyList()
        val profileId = spotifyProfileId(source)
        val history = source.getRecentlyPlayed(limit = 50)
        val feed = mapSpotifyRecentlyPlayedToActivities(history, profileId).take(limit)
        return spotifyActivityArtwork.withPortraits(profileId, feed)
    }

    /**
     * Fetches missing artist portraits for Spotify Activities artists one at a time, yielding
     * between requests via [awaitTurn] and stopping when rate-limited.
     */
    suspend fun fillSpotifyActivityArtistPortraits(
        artistIds: List<String>,
        awaitTurn: suspend () -> Unit,
        onPortrait: (artistId: String, url: String) -> Unit,
    ): SpotifyPortraitPassEnd {
        val source = activeSource.value as? SpotifyMusicSource ?: return SpotifyPortraitPassEnd.Done
        return spotifyActivityArtwork.fetchMissing(
            profileId = spotifyProfileId(source),
            artistIds = artistIds,
            fetch = source::getArtistPortrait,
            awaitTurn = awaitTurn,
            onPortrait = onPortrait,
        )
    }

    private fun mapSpotifyRecentlyPlayedToActivities(
        history: List<SpotifyPlayHistoryObject>,
        profileId: String,
    ): List<ActivityEvent> {
        val byEntity = LinkedHashMap<String, ActivityEvent>()
        fun offer(event: ActivityEvent) {
            byEntity.getOrPut("${event.entityType}:${event.entityId}") { event }
        }
        history.forEach { play ->
            val track = play.track ?: return@forEach
            val playedAt = parseSpotifyPlayedAt(play.playedAt)
            val album = track.album
            val artist = track.artists.firstOrNull()
            if (album != null) {
                offer(
                    ActivityEvent(
                        entityType = ActivityEntityType.ALBUM.name,
                        actionType = ActivityActionType.PLAYED.name,
                        entityId = album.id,
                        profileId = profileId,
                        provider = MediaId.PROVIDER_SPOTIFY,
                        title = album.name,
                        subtitle = album.artists.firstOrNull()?.name ?: artist?.name.orEmpty(),
                        coverArtId = album.images.firstOrNull()?.url,
                        albumId = album.id,
                        artistId = album.artists.firstOrNull()?.id,
                        timestamp = playedAt,
                    ),
                )
            }
            if (artist != null) {
                offer(
                    ActivityEvent(
                        entityType = ActivityEntityType.ARTIST.name,
                        actionType = ActivityActionType.PLAYED.name,
                        entityId = artist.id,
                        profileId = profileId,
                        provider = MediaId.PROVIDER_SPOTIFY,
                        title = artist.name,
                        subtitle = "Artist",
                        coverArtId = album?.images?.firstOrNull()?.url,
                        artistId = artist.id,
                        timestamp = playedAt,
                    ),
                )
            }
            val trackId = track.id
            if (trackId != null) {
                offer(
                    ActivityEvent(
                        entityType = ActivityEntityType.SONG.name,
                        actionType = ActivityActionType.PLAYED.name,
                        entityId = trackId,
                        profileId = profileId,
                        provider = MediaId.PROVIDER_SPOTIFY,
                        title = track.name,
                        subtitle = artist?.name.orEmpty(),
                        coverArtId = album?.images?.firstOrNull()?.url,
                        songId = trackId,
                        albumId = album?.id,
                        artistId = artist?.id,
                        timestamp = playedAt,
                    ),
                )
            }
        }
        return byEntity.values.toList()
    }

    private fun parseSpotifyPlayedAt(raw: String?): Long =
        raw?.let { runSuspendCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: clock()

    suspend fun getRecentMemoryActivities(limit: Int = 48): List<ActivityEvent> {
        val provider = activeSource.value?.id ?: return emptyList()
        val profileId = activeProfileId.value ?: return emptyList()
        return database.activityEventDao()
            .getRecentEvents(profileId, provider, limit * 10)
            .first()
            .filter { it.actionType == ActivityActionType.PLAYED.name }
            .filter { it.entityType == ActivityEntityType.ALBUM.name }
            .let(::collapseToLatestUnique)
            .asSequence()
            .take(limit)
            .toList()
    }

    suspend fun getMostRecentPlay(trackId: MediaId): PlayHistory? =
        activeProfileId.value?.let { profileId ->
            database.playHistoryDao().getMostRecentPlay(trackId.rawId, trackId.provider, profileId)
        }

    suspend fun getAlbumLastPlayed(albumId: MediaId): Long? =
        activeProfileId.value?.let { profileId ->
            database.playHistoryDao().getAlbumLastPlayed(albumId.rawId, albumId.provider, profileId)
        }

    /** Returns local play count and top played tracks for an artist on the active profile. */
    suspend fun getArtistListening(
        artistId: MediaId,
        artistName: String,
        albumIds: List<MediaId>,
        topLimit: Int = 5,
    ): ArtistListening? {
        val profileId = activeProfileId.value ?: return null
        val dao = database.playHistoryDao()
        val rawAlbumIds = albumIds.filter { it.provider == artistId.provider }.map { it.rawId }
        val stats = dao.getArtistPlayStats(profileId, artistId.provider, rawAlbumIds, artistName)
        val top = if (stats.playCount > 0) {
            dao.getArtistTopSongs(profileId, artistId.provider, rawAlbumIds, artistName, topLimit)
        } else {
            emptyList()
        }
        return ArtistListening(stats.playCount, top)
    }

    /**
     * Aggregates play counts and rated status per album across [albumIds] for the active profile,
     * chunking queries to stay under SQLite's legacy bind-parameter limit.
     */
    suspend fun getAlbumEngagement(albumIds: List<MediaId>): Map<MediaId, AlbumEngagement> {
        val profileId = activeProfileId.value ?: return emptyMap()
        val out = mutableMapOf<MediaId, AlbumEngagement>()
        albumIds.distinct().groupBy { it.provider }.forEach { (provider, ids) ->
            ids.map { it.rawId }.chunked(ENGAGEMENT_CHUNK).forEach { raw ->
                val plays = database.playHistoryDao().getAlbumPlayCounts(profileId, provider, raw)
                val rated = database.localRatingDao().getRatedAlbumIds(provider, profileId, raw).toSet()
                plays.forEach { row ->
                    out[MediaId(provider, row.albumId)] = AlbumEngagement(row.playCount, row.albumId in rated)
                }
                (rated - plays.map { it.albumId }.toSet()).forEach { id ->
                    out[MediaId(provider, id)] = AlbumEngagement(plays = 0, rated = true)
                }
            }
        }
        return out
    }

    /** Best-effort telemetry recording an album page visit. */
    suspend fun recordAlbumVisit(album: Album) {
        val profileId = activeProfileId.value ?: return
        runSuspendCatching {
            database.activityEventDao().insert(
                ActivityEvent(
                    entityType = ActivityEntityType.ALBUM.name,
                    actionType = ActivityActionType.VISITED.name,
                    entityId = album.id.rawId,
                    profileId = profileId,
                    provider = album.id.provider,
                    title = album.name,
                    subtitle = album.artist.orEmpty(),
                    coverArtId = CoverRef.toStorageKey(album.coverArt)
                        ?: album.id.rawId.takeIf { album.id.provider == MediaId.PROVIDER_SUBSONIC },
                    albumId = album.id.rawId,
                    artistId = album.artistId?.rawId,
                ),
            )
        }
    }

    /** Best-effort telemetry recording an artist page visit. */
    suspend fun recordArtistVisit(artist: ArtistDetail) {
        val profileId = activeProfileId.value ?: return
        runSuspendCatching {
            database.activityEventDao().insert(
                ActivityEvent(
                    entityType = ActivityEntityType.ARTIST.name,
                    actionType = ActivityActionType.VISITED.name,
                    entityId = artist.id.rawId,
                    profileId = profileId,
                    provider = artist.id.provider,
                    title = artist.name,
                    subtitle = "Artist",
                    coverArtId = CoverRef.toStorageKey(artist.coverArt),
                    artistId = artist.id.rawId,
                ),
            )
        }
    }

    private fun spotifyProfileId(source: SpotifyMusicSource): String =
        source.profileId
            ?: activeProfileId.value
            ?: throw SubsonicException(code = -1, message = "No active profile")

    private fun buildPlaybackActivity(
        track: Track,
        activityContext: ActivityContext,
        profileId: String,
    ): ActivityEvent {
        val trackProvider = track.id.provider
        return when (activityContext) {
            is ActivityContext.Album -> ActivityEvent(
                entityType = ActivityEntityType.ALBUM.name,
                actionType = ActivityActionType.PLAYED.name,
                entityId = activityContext.albumId,
                profileId = profileId,
                provider = trackProvider,
                title = activityContext.albumName,
                subtitle = activityContext.artistName.orEmpty()
                    .ifBlank { track.artist.orEmpty() },
                coverArtId = activityContext.coverArtId
                    ?: CoverRef.toStorageKey(track.coverArt)
                    ?: fallbackCoverKeyForSubsonic(trackProvider, track.albumId?.rawId),
                songId = track.id.rawId,
                albumId = activityContext.albumId,
                artistId = activityContext.artistId ?: track.artistId?.rawId,
            )

            is ActivityContext.Artist -> ActivityEvent(
                entityType = ActivityEntityType.ARTIST.name,
                actionType = ActivityActionType.PLAYED.name,
                entityId = activityContext.artistId,
                profileId = profileId,
                provider = trackProvider,
                title = activityContext.artistName,
                subtitle = "Artist",
                coverArtId = activityContext.coverArtId
                    ?: CoverRef.toStorageKey(track.coverArt),
                songId = track.id.rawId,
                albumId = track.albumId?.rawId,
                artistId = activityContext.artistId,
            )

            is ActivityContext.Playlist -> ActivityEvent(
                entityType = ActivityEntityType.PLAYLIST.name,
                actionType = ActivityActionType.PLAYED.name,
                entityId = activityContext.playlistId,
                profileId = profileId,
                provider = trackProvider,
                title = activityContext.playlistName,
                subtitle = activityContext.owner.orEmpty().ifBlank { "Playlist" },
                coverArtId = activityContext.coverArtId
                    ?: CoverRef.toStorageKey(track.coverArt)
                    ?: fallbackCoverKeyForSubsonic(trackProvider, track.albumId?.rawId),
                songId = track.id.rawId,
                albumId = track.albumId?.rawId,
                artistId = track.artistId?.rawId,
            )

            is ActivityContext.Blend,
            is ActivityContext.LikedSongs,
            ActivityContext.None,
            -> ActivityEvent(
                entityType = ActivityEntityType.SONG.name,
                actionType = ActivityActionType.PLAYED.name,
                entityId = track.id.rawId,
                profileId = profileId,
                provider = trackProvider,
                title = track.title.orEmpty(),
                subtitle = track.artist.orEmpty(),
                coverArtId = CoverRef.toStorageKey(track.coverArt)
                    ?: fallbackCoverKeyForSubsonic(trackProvider, track.albumId?.rawId),
                songId = track.id.rawId,
                albumId = track.albumId?.rawId,
                artistId = track.artistId?.rawId,
            )
        }
    }

    private fun fallbackCoverKeyForSubsonic(provider: String, albumRawId: String?): String? =
        albumRawId?.takeIf { provider == MediaId.PROVIDER_SUBSONIC }
}

private const val ENGAGEMENT_CHUNK = 400

internal fun collapseToLatestUnique(events: List<ActivityEvent>): List<ActivityEvent> {
    val seenKeys = mutableSetOf<String>()
    val collapsed = mutableListOf<ActivityEvent>()
    events.forEach { event ->
        val stableKey = "${event.actionType}:${event.entityType}:${event.entityId}:${event.provider}"
        if (seenKeys.add(stableKey)) {
            collapsed += event
        }
    }
    return collapsed
}
