package com.gpo.yoin.wear.stream

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.gpo.yoin.shared.data.model.SongInfo
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearTrackRow
import com.gpo.yoin.shared.release.ContentRating

/** A song the watch can stream: a Subsonic song of [profileId], with what the player and the phone need. */
data class WatchTrack(
    val profileId: String,
    /** Raw Subsonic song id. */
    val rawId: String,
    val title: String,
    val artist: String?,
    val album: String?,
    /** Raw Subsonic album id. */
    val albumId: String?,
    val coverArtId: String?,
    val durationMs: Long,
    val starred: Boolean,
    /** The album's track number, disc and explicit mark, for the track list (not carried through the player). */
    val number: Int? = null,
    val disc: Int? = null,
    val explicit: Boolean = false,
) {
    /** `subsonic:<rawId>`, the id the phone files ratings and plays under. */
    val trackId: String get() = "subsonic:$rawId"

    /** This song as a row of the watch's track list (no rating: that is the phone's). */
    fun row(): WearTrackRow = WearTrackRow(
        id = trackId,
        title = title,
        artist = artist?.takeIf { it.isNotBlank() },
        durationMs = durationMs,
        number = number,
        disc = disc,
        explicit = explicit,
    )

    companion object {
        fun of(profileId: String, song: SongInfo): WatchTrack = WatchTrack(
            profileId = profileId,
            rawId = song.id,
            title = song.title.orEmpty(),
            artist = song.artist,
            album = song.album,
            albumId = song.albumId,
            coverArtId = song.coverArtId,
            durationMs = (song.durationSec ?: 0) * 1_000L,
            starred = song.starred,
            number = song.track,
            disc = song.disc,
            explicit = song.contentRating == ContentRating.Explicit,
        )
    }
}

/**
 * How a [WatchTrack] travels through Media3. No URL in a media item ever carries the token: the stream is
 * `yoin-stream://<profileId>/<songId>` and the cover `yoin-cover://<profileId>/<coverArtId>`, resolved to the
 * signed Subsonic URL only inside the player's data source ([StreamResolver]) — the session hands media items
 * to the system's media controls and other controllers. The stable URIs are also the keys P3's downloads will
 * cache under.
 */
object WatchMedia {
    const val STREAM_SCHEME = "yoin-stream"
    const val COVER_SCHEME = "yoin-cover"

    private const val KEY_PROFILE = "yoin.profile"
    private const val KEY_ALBUM_ID = "yoin.albumId"
    private const val KEY_COVER_ID = "yoin.coverArtId"
    private const val KEY_STARRED = "yoin.starred"
    private const val KEY_DURATION = "yoin.durationMs"
    private const val KEY_CONTEXT_ENTITY = "yoin.context.entity"
    private const val KEY_CONTEXT_ID = "yoin.context.id"
    private const val KEY_CONTEXT_TITLE = "yoin.context.title"
    private const val KEY_CONTEXT_SUBTITLE = "yoin.context.subtitle"
    private const val KEY_CONTINUED = "yoin.continued"

    fun streamUri(profileId: String, rawId: String): Uri =
        Uri.Builder().scheme(STREAM_SCHEME).authority(profileId).appendPath(rawId).build()

    fun coverUri(profileId: String, coverArtId: String): Uri =
        Uri.Builder().scheme(COVER_SCHEME).authority(profileId).appendPath(coverArtId).build()

    /**
     * [track] as a media item. [context] is the album or playlist the queue came from (moving it to the phone
     * starts that); [continued] marks a song that came over from the phone mid-play (its history row is there).
     */
    fun item(track: WatchTrack, context: WearContinue?, continued: Boolean = false): MediaItem {
        val extras = Bundle().apply {
            putString(KEY_PROFILE, track.profileId)
            putString(KEY_ALBUM_ID, track.albumId)
            putString(KEY_COVER_ID, track.coverArtId)
            putBoolean(KEY_STARRED, track.starred)
            putLong(KEY_DURATION, track.durationMs)
            context?.let {
                putString(KEY_CONTEXT_ENTITY, it.entity.name)
                putString(KEY_CONTEXT_ID, it.id)
                putString(KEY_CONTEXT_TITLE, it.title)
                putString(KEY_CONTEXT_SUBTITLE, it.subtitle)
            }
            putBoolean(KEY_CONTINUED, continued)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setArtworkUri(track.coverArtId?.let { coverUri(track.profileId, it) })
            .setDurationMs(track.durationMs.takeIf { it > 0L })
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(track.trackId)
            .setUri(streamUri(track.profileId, track.rawId))
            .setMediaMetadata(metadata)
            .build()
    }

    /** [item] with its stream URI put back (a controller's copy may arrive without one). */
    fun withStreamUri(item: MediaItem): MediaItem {
        if (item.localConfiguration != null) return item
        val track = track(item) ?: return item
        return item.buildUpon().setUri(streamUri(track.profileId, track.rawId)).build()
    }

    fun track(item: MediaItem): WatchTrack? {
        val extras = item.mediaMetadata.extras ?: return null
        val profileId = extras.getString(KEY_PROFILE) ?: return null
        val rawId = item.mediaId.removePrefix("subsonic:").takeIf { it.isNotBlank() && it != item.mediaId } ?: return null
        return WatchTrack(
            profileId = profileId,
            rawId = rawId,
            title = item.mediaMetadata.title?.toString().orEmpty(),
            artist = item.mediaMetadata.artist?.toString(),
            album = item.mediaMetadata.albumTitle?.toString(),
            albumId = extras.getString(KEY_ALBUM_ID),
            coverArtId = extras.getString(KEY_COVER_ID),
            durationMs = extras.getLong(KEY_DURATION),
            starred = extras.getBoolean(KEY_STARRED),
        )
    }

    fun context(item: MediaItem): WearContinue? {
        val extras = item.mediaMetadata.extras ?: return null
        val entity = extras.getString(KEY_CONTEXT_ENTITY)?.let { runCatching { WearEntity.valueOf(it) }.getOrNull() }
            ?: return null
        val id = extras.getString(KEY_CONTEXT_ID) ?: return null
        return WearContinue(
            entity = entity,
            id = id,
            title = extras.getString(KEY_CONTEXT_TITLE).orEmpty(),
            subtitle = extras.getString(KEY_CONTEXT_SUBTITLE),
        )
    }

    fun continued(item: MediaItem): Boolean = item.mediaMetadata.extras?.getBoolean(KEY_CONTINUED) == true
}
