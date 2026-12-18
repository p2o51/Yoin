package com.gpo.yoin.widget

import android.content.Context
import androidx.core.content.edit
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.ui.component.albumDisplayName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Where the user stopped, for Continue playing (接着听): what was playing (the album, playlist or Liked Songs it was
 * playing from), which song and how far in. Written by [WidgetNowPlaying] on the moments the widget refreshes
 * anyway — a pause, a song change, playback stopping — never on progress ticks, so [positionMs] is exact after a
 * pause and the song's start after a song change. One point per account ([profileId]).
 *
 * The cover is kept as a [CoverRef] storage key, never a resolved URL (a Subsonic URL carries credentials).
 */
@Serializable
internal data class WidgetResumePoint(
    val profileId: String,
    val provider: String,
    val context: Kind = Kind.None,
    val contextId: String? = null,
    val contextName: String? = null,
    /** Full MediaId string of the song. */
    val trackId: String,
    val trackTitle: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val coverKey: String? = null,
    /** The song's place in the queue it was playing from; a hint when the id no longer matches. */
    val trackIndex: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val savedAt: Long = 0L,
) {
    enum class Kind { None, Album, Playlist, LikedSongs, Artist }

    val track: MediaId? get() = MediaId.parseOrNull(trackId)

    /** The thing the idle widget names: the album or playlist, else the song's album, else the song. */
    val displayTitle: String
        get() = contextName?.takeIf { context != Kind.None && it.isNotBlank() }
            ?.let { if (context == Kind.Album) albumDisplayName(it, provider) else it }
            ?: albumName?.takeIf(String::isNotBlank)?.let { albumDisplayName(it, provider) }
            ?: trackTitle.orEmpty()

    /** True when playing from here would not start at the very top of what [displayTitle] names. */
    val isMidway: Boolean get() = trackIndex > 0 || positionMs >= MIDWAY_MIN_MS

    fun activityContext(): ActivityContext {
        val id = contextId?.takeIf(String::isNotBlank)
        return when (context) {
            Kind.None -> ActivityContext.None
            Kind.Album -> id?.let { ActivityContext.Album(albumId = it, albumName = contextName.orEmpty()) }
                ?: ActivityContext.None
            Kind.Playlist -> id?.let { ActivityContext.Playlist(playlistId = it, playlistName = contextName.orEmpty()) }
                ?: ActivityContext.None
            Kind.Artist -> id?.let { ActivityContext.Artist(artistId = it, artistName = contextName.orEmpty()) }
                ?: ActivityContext.None
            Kind.LikedSongs -> contextName?.let { ActivityContext.LikedSongs(name = it) } ?: ActivityContext.LikedSongs()
        }
    }

    companion object {
        /** Under this much into the first song, playing from here is playing from the top. */
        const val MIDWAY_MIN_MS = 5_000L

        fun of(
            profileId: String,
            track: Track,
            trackIndex: Int,
            positionMs: Long,
            durationMs: Long,
            activityContext: ActivityContext,
            now: Long,
        ): WidgetResumePoint {
            val (kind, id, name) = when (activityContext) {
                ActivityContext.None -> Triple(Kind.None, null, null)
                is ActivityContext.Album -> Triple(Kind.Album, activityContext.albumId, activityContext.albumName)
                is ActivityContext.Playlist -> Triple(Kind.Playlist, activityContext.playlistId, activityContext.playlistName)
                is ActivityContext.Artist -> Triple(Kind.Artist, activityContext.artistId, activityContext.artistName)
                is ActivityContext.LikedSongs -> Triple(Kind.LikedSongs, null, activityContext.name)
                is ActivityContext.Blend -> Triple(Kind.None, null, activityContext.blendName)
            }
            return WidgetResumePoint(
                profileId = profileId,
                provider = track.id.provider,
                context = kind,
                contextId = id,
                contextName = name,
                trackId = track.id.toString(),
                trackTitle = track.title,
                artistName = track.artist,
                albumName = track.album,
                coverKey = CoverRef.toStorageKey(track.coverArt),
                trackIndex = trackIndex.coerceAtLeast(0),
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L),
                savedAt = now,
            )
        }
    }
}

/** Where a cold resume starts in the songs read back for a [WidgetResumePoint]. */
internal data class WidgetResumeStart(val index: Int, val positionMs: Long)

/**
 * The song and spot to resume [point] at, in [tracks] (its album / playlist / Liked Songs read again). The song is
 * found by id (a playlist may have moved it); a song that is gone resumes at its old place from the top, clamped to
 * the list. A song stopped within [END_GUARD_MS] of its end resumes at the next one (there is nothing left to hear),
 * or at the top of the last one. Null when there is nothing to play.
 */
internal fun widgetResumeStart(point: WidgetResumePoint, tracks: List<Track>): WidgetResumeStart? {
    if (tracks.isEmpty()) return null
    val byId = tracks.indexOfFirst { it.id.toString() == point.trackId }
    if (byId < 0) return WidgetResumeStart(point.trackIndex.coerceIn(0, tracks.lastIndex), 0L)
    val durationMs = tracks[byId].durationSec?.let { it * 1_000L }?.takeIf { it > 0 } ?: point.durationMs
    val nearEnd = durationMs > 0 && point.positionMs >= durationMs - END_GUARD_MS
    return when {
        nearEnd && byId < tracks.lastIndex -> WidgetResumeStart(byId + 1, 0L)
        nearEnd -> WidgetResumeStart(byId, 0L)
        else -> WidgetResumeStart(byId, point.positionMs.coerceAtLeast(0L))
    }
}

internal const val END_GUARD_MS = 5_000L

/** One [WidgetResumePoint] per account, in a small preferences file (the widget's own, not backed up). */
internal class WidgetResumeStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun read(profileId: String?): WidgetResumePoint? {
        profileId ?: return null
        val raw = prefs.getString(key(profileId), null) ?: return null
        return runCatching { json.decodeFromString(WidgetResumePoint.serializer(), raw) }.getOrNull()
    }

    fun write(point: WidgetResumePoint) {
        prefs.edit { putString(key(point.profileId), json.encodeToString(WidgetResumePoint.serializer(), point)) }
    }

    private fun key(profileId: String) = "point:$profileId"

    companion object {
        private const val PREFS = "widget_resume"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
