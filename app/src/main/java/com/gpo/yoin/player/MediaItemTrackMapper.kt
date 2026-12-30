package com.gpo.yoin.player

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.MusicSource
import java.util.UUID

/** Active playback engine driving [PlaybackManager]. */
internal enum class PlaybackBackend {
    NONE,
    LOCAL,
    SPOTIFY_REMOTE,
    BLEND,
}

/**
 * Builds a Media3 [MediaItem] for [track] via [source]'s [PlaybackHandle], carrying track
 * metadata, audio format, ReplayGain, and queue-entry flags in [MediaMetadata.extras].
 */
internal suspend fun buildMediaItem(
    track: Track,
    source: MusicSource,
    userQueued: Boolean = false,
): MediaItem {
    val handle = source.playback().handleFor(track)
    val streamUrl = when (handle) {
        is PlaybackHandle.DirectStream -> handle.uri
        is PlaybackHandle.ExternalController -> {
            require(handle.type == PlaybackHandle.ControllerType.APPLE_MUSIC_KIT)
            null // DRM streams never become URLs or enter ExoPlayer's cache.
        }
    }
    if (handle is PlaybackHandle.DirectStream && track.id.provider == MediaId.PROVIDER_SUBSONIC) {
        SubsonicSourceBitrates.record(track.id.rawId, track.audioFormat?.bitRateKbps)
    }
    val artworkUri = track.coverArt
        ?.let { ref -> source.resolveCoverUrl(ref, CoverSizes.heroPx) }
        ?.let(Uri::parse)

    val extras = Bundle().apply {
        if (handle is PlaybackHandle.ExternalController &&
            handle.type == PlaybackHandle.ControllerType.APPLE_MUSIC_KIT
        ) {
            putString(EXTRA_APPLE_MUSIC_CATALOG_ID, handle.payload as String)
        }
        putString(EXTRA_MEDIA_ID, track.id.toString())
        putString(EXTRA_PROVIDER, track.id.provider)
        putString(EXTRA_ARTIST_ID, track.artistId?.toString())
        putString(EXTRA_ALBUM_ID, track.albumId?.toString())
        putString(EXTRA_COVER_ART, (track.coverArt as? CoverRef.SourceRelative)?.coverArtId)
        putString(EXTRA_COVER_URL, (track.coverArt as? CoverRef.Url)?.url)
        putString(EXTRA_CONTENT_TYPE, track.extras["subsonic.contentType"])
        track.durationSec?.let { putInt(EXTRA_DURATION, it) }
        track.trackNumber?.let { putInt(EXTRA_TRACK, it) }
        track.year?.let { putInt(EXTRA_YEAR, it) }
        putString(EXTRA_GENRE, track.genre)
        putBoolean(EXTRA_STARRED, track.isStarred)
        track.userRating?.let { putInt(EXTRA_USER_RATING, it) }
        track.discNumber?.let { putInt(EXTRA_DISC_NUMBER, it) }
        track.contentRating?.let { putString(EXTRA_CONTENT_RATING, it.name) }
        track.audioFormat?.let { putBundle(EXTRA_AUDIO_FORMAT, it.toBundle()) }
        track.replayGain?.let { putBundle(EXTRA_REPLAY_GAIN, it.toBundle()) }
        if (track.extras.isNotEmpty()) {
            putBundle(EXTRA_TRACK_EXTRAS, Bundle().apply { track.extras.forEach(::putString) })
        }
        putString(EXTRA_QUEUE_ENTRY, UUID.randomUUID().toString())
        if (userQueued) putBoolean(EXTRA_USER_QUEUED, true)
    }

    val metadata = MediaMetadata.Builder()
        .setTitle(track.title)
        .setArtist(track.artist)
        .setAlbumTitle(track.album)
        .setArtworkUri(artworkUri)
        .setTrackNumber(track.trackNumber)
        .setExtras(extras)
        .build()

    return MediaItem.Builder()
        .setMediaId(track.id.toString())
        .setUri(streamUrl)
        .setMimeType(track.extras["subsonic.contentType"])
        .setMediaMetadata(metadata)
        .build()
}

/** Reconstructs a neutral [Track] from a Media3 [MediaItem] built by [buildMediaItem]. */
internal fun MediaItem.toTrack(): Track {
    val extras = mediaMetadata.extras
    val idString = extras?.getString(EXTRA_MEDIA_ID) ?: mediaId
    val id = MediaId.parseOrNull(idString)
        ?: MediaId.subsonic(mediaId) // legacy session fallback
    val coverRef: CoverRef? = extras?.getString(EXTRA_COVER_URL)?.let(CoverRef::Url)
        ?: extras?.getString(EXTRA_COVER_ART)?.let(CoverRef::SourceRelative)
    return Track(
        id = id,
        title = mediaMetadata.title?.toString(),
        artist = mediaMetadata.artist?.toString(),
        artistId = extras?.getString(EXTRA_ARTIST_ID)?.let(MediaId::parseOrNull),
        album = mediaMetadata.albumTitle?.toString(),
        albumId = extras?.getString(EXTRA_ALBUM_ID)?.let(MediaId::parseOrNull),
        coverArt = coverRef,
        durationSec = extras?.takeIf { it.containsKey(EXTRA_DURATION) }?.getInt(EXTRA_DURATION),
        trackNumber = extras?.takeIf { it.containsKey(EXTRA_TRACK) }?.getInt(EXTRA_TRACK),
        year = extras?.takeIf { it.containsKey(EXTRA_YEAR) }?.getInt(EXTRA_YEAR),
        genre = extras?.getString(EXTRA_GENRE),
        userRating = extras?.takeIf { it.containsKey(EXTRA_USER_RATING) }?.getInt(EXTRA_USER_RATING),
        isStarred = extras?.getBoolean(EXTRA_STARRED, false) == true,
        extras = extras?.trackExtras().orEmpty(),
        audioFormat = extras?.getBundle(EXTRA_AUDIO_FORMAT)?.toAudioFormat(),
        replayGain = extras?.getBundle(EXTRA_REPLAY_GAIN)?.toReplayGain(),
        discNumber = extras?.takeIf { it.containsKey(EXTRA_DISC_NUMBER) }?.getInt(EXTRA_DISC_NUMBER),
        contentRating = ContentRating.fromStorage(extras?.getString(EXTRA_CONTENT_RATING)),
    )
}

internal fun Bundle.trackExtras(): Map<String, String> {
    val carried = getBundle(EXTRA_TRACK_EXTRAS)
        ?.let { bundle -> bundle.keySet().mapNotNull { key -> bundle.getString(key)?.let { key to it } }.toMap() }
    if (carried != null) return carried
    return getString(EXTRA_CONTENT_TYPE)?.let { mapOf("subsonic.contentType" to it) }.orEmpty()
}

internal fun MediaItem.isUserQueued(): Boolean =
    mediaMetadata.extras?.getBoolean(EXTRA_USER_QUEUED, false) == true

/** The same song as another entry of the queue: an entry's id is its own. */
internal fun MediaItem.asNewQueueEntry(): MediaItem {
    val extras = Bundle(mediaMetadata.extras ?: Bundle.EMPTY).apply { putString(EXTRA_QUEUE_ENTRY, UUID.randomUUID().toString()) }
    return buildUpon().setMediaMetadata(mediaMetadata.buildUpon().setExtras(extras).build()).build()
}

internal fun MediaItem.queueEntryId(index: Int): String =
    mediaMetadata.extras?.getString(EXTRA_QUEUE_ENTRY) ?: "i$index"

/**
 * Window indices of [timeline] that play after [current] in play order ([shuffle] follows the
 * timeline's shuffle order), without wrapping.
 */
internal fun upcomingOrder(timeline: Timeline, current: Int, shuffle: Boolean): List<Int> {
    if (current < 0 || current >= timeline.windowCount) return emptyList()
    val order = mutableListOf<Int>()
    var index = timeline.getNextWindowIndex(current, Player.REPEAT_MODE_OFF, shuffle)
    while (index != C.INDEX_UNSET && order.size < timeline.windowCount) {
        order += index
        index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, shuffle)
    }
    return order
}

/** Formats a [PlaybackHandle] for [PlayTrace] without exposing stream credentials or headers. */
internal fun PlaybackHandle.traceLabel(): String = when (this) {
    is PlaybackHandle.DirectStream -> "stream ${PlayTrace.describe(uri)}"
    is PlaybackHandle.ExternalController -> "controller $type"
}

internal const val EXTRA_APPLE_MUSIC_CATALOG_ID = "appleMusicCatalogId"
private const val EXTRA_MEDIA_ID = "media_id"
private const val EXTRA_PROVIDER = "provider"
private const val EXTRA_ALBUM_ID = "album_id"
private const val EXTRA_ARTIST_ID = "artist_id"
private const val EXTRA_COVER_ART = "cover_art"
private const val EXTRA_COVER_URL = "cover_url"
private const val EXTRA_DURATION = "duration_secs"
private const val EXTRA_CONTENT_TYPE = "subsonic_content_type"
private const val EXTRA_TRACK = "track"
private const val EXTRA_YEAR = "year"
private const val EXTRA_GENRE = "genre"
private const val EXTRA_STARRED = "starred"
private const val EXTRA_USER_RATING = "user_rating"
private const val EXTRA_DISC_NUMBER = "disc_number"
private const val EXTRA_CONTENT_RATING = "content_rating"
private const val EXTRA_AUDIO_FORMAT = "audio_format"
private const val EXTRA_TRACK_EXTRAS = "track_extras"
private const val EXTRA_QUEUE_ENTRY = "yoin_queue_entry"
private const val EXTRA_USER_QUEUED = "yoin_user_queued"
